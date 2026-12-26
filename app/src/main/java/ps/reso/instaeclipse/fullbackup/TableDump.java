package ps.reso.instaeclipse.fullbackup;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import ps.reso.instaeclipse.library.core.Sql;

/**
 * The rows of a database, table by table, for the full backup, and back into a database that may
 * already have rows.
 *
 * <p>Rows are copied rather than the file: a copied file would throw away what the phone has now and
 * would be tied to one schema version, while rows go into whatever tables the installed version made.
 * Reading pages by rowid without holding a transaction, so a long backup doesn't keep anything else
 * from being written. Restoring is one transaction per database: all of it, or nothing.</p>
 */
public final class TableDump {
    private static final int MAGIC = 0x49455244; // "IERD"
    private static final int FORMAT = 1;
    private static final int PAGE = 100;
    private static final int MAX_CELL = 64 << 20;

    private TableDump() { }

    /** How one table travels. */
    public static final class Table {
        final String name;
        final Set<String> omitted = new HashSet<>();
        final Map<String, Ref> refs = new HashMap<>();
        final Map<String, UnaryOperator<Object>> fixes = new HashMap<>();
        List<String> key = new ArrayList<>(), match = new ArrayList<>(), fill = new ArrayList<>(),
                min = new ArrayList<>(), max = new ArrayList<>(), scope = new ArrayList<>();

        public Table(String name) { this.name = name; }

        /** Columns that aren't copied: a row number that means nothing on another phone. */
        public Table omit(String... columns) { omitted.addAll(Arrays.asList(columns)); return this; }
        /** Two rows with the same values here are the same row, beside the table's own unique indexes. */
        public Table key(String... columns) { key = Arrays.asList(columns); return this; }
        /** Finds the phone's row for {@link #fill}, {@link #min} and {@link #max}; {@link #key} when not set. */
        public Table match(String... columns) { match = Arrays.asList(columns); return this; }
        /** Empty on the phone and known in the backup: taken from the backup. */
        public Table fill(String... columns) { fill = Arrays.asList(columns); return this; }
        public Table min(String... columns) { min = Arrays.asList(columns); return this; }
        public Table max(String... columns) { max = Arrays.asList(columns); return this; }
        /** Rows are only added where the phone has none with the same values here (a list that is replaced whole). */
        public Table scope(String... columns) { scope = Arrays.asList(columns); return this; }
        /** {@code column} is the {@code id} of a row in {@code parent}, which {@code natural} identifies on any phone. */
        public Table ref(String column, String parent, String... natural) {
            refs.put(column, new Ref(parent, Arrays.asList(natural)));
            return this;
        }
        public Table fix(String column, UnaryOperator<Object> how) { fixes.put(column, how); return this; }

        List<String> matching() { return match.isEmpty() ? key : match; }
    }

    private static final class Ref {
        final String parent;
        final List<String> natural;
        Ref(String parent, List<String> natural) { this.parent = parent; this.natural = natural; }
    }

    /** Thrown for a dump that can't be used; nothing was changed then. */
    public static final class BadDump extends IOException {
        BadDump(String why) { super(why); }
    }

    // ---- backup ----

    /** @return rows written. {@code sink} stays open. */
    public static long write(Sql sql, List<Table> tables, OutputStream sink) throws IOException {
        DataOutputStream out = new DataOutputStream(sink);
        out.writeInt(MAGIC);
        out.writeInt(FORMAT);
        out.writeInt(sql.userVersion());
        long rows = 0;
        for (Table t : tables) {
            List<String> columns = columns(sql, t.name);
            columns.removeAll(t.omitted);
            if (columns.isEmpty()) continue;
            out.writeByte('T');
            out.writeUTF(t.name);
            out.writeInt(columns.size());
            for (String c : columns) out.writeUTF(c);
            Map<Object, List<Object>> parents = new HashMap<>();
            long after = Long.MIN_VALUE;
            while (true) {
                List<Map<String, Object>> page = sql.query("SELECT rowid AS ie_row, * FROM " + quote(t.name)
                        + " WHERE rowid > " + after + " ORDER BY rowid LIMIT " + PAGE);
                for (Map<String, Object> row : page) {
                    after = Sql.Rows.getLong(row, "ie_row");
                    out.writeByte('R');
                    for (String c : columns) {
                        Ref ref = t.refs.get(c);
                        Object v = row.get(c);
                        if (ref == null || v == null) value(out, v);
                        else {
                            List<Object> natural = parents.get(v);
                            if (natural == null) parents.put(v, natural = natural(sql, ref, v));
                            out.writeByte(5);
                            out.writeByte(natural.size());
                            for (Object n : natural) value(out, n);
                        }
                    }
                    rows++;
                }
                if (page.size() < PAGE) break;
            }
            out.writeByte('E');
        }
        out.writeByte('Z');
        out.flush();
        return rows;
    }

    private static List<Object> natural(Sql sql, Ref ref, Object id) {
        List<Map<String, Object>> found = sql.query("SELECT * FROM " + quote(ref.parent) + " WHERE id=?", id);
        List<Object> out = new ArrayList<>();
        if (!found.isEmpty()) for (String c : ref.natural) out.add(found.get(0).get(c));
        return out; // empty: the parent is gone, and the row isn't restored
    }

    static List<String> columns(Sql sql, String table) {
        List<String> out = new ArrayList<>();
        for (Map<String, Object> row : sql.query("PRAGMA table_info(" + quote(table) + ")")) {
            out.add(Sql.Rows.getString(row, "name"));
        }
        return out;
    }

    private static String quote(String name) {
        if (!name.matches("[A-Za-z_][A-Za-z0-9_]*")) throw new IllegalArgumentException("name");
        return '"' + name + '"';
    }

    private static void value(DataOutputStream out, Object v) throws IOException {
        if (v == null) out.writeByte(0);
        else if (v instanceof Double || v instanceof Float) {
            out.writeByte(2);
            out.writeDouble(((Number) v).doubleValue());
        } else if (v instanceof Number) {
            out.writeByte(1);
            out.writeLong(((Number) v).longValue());
        } else {
            byte[] bytes = v instanceof byte[] ? (byte[]) v : v.toString().getBytes(StandardCharsets.UTF_8);
            out.writeByte(v instanceof byte[] ? 4 : 3);
            out.writeInt(bytes.length);
            out.write(bytes);
        }
    }

    // ---- restore ----

    /**
     * Adds the rows the phone doesn't have. The phone's own rows stay; only what a {@link Table} says
     * may be completed is.
     *
     * @return rows added
     */
    public static long read(Sql sql, List<Table> tables, InputStream source) throws IOException {
        DataInputStream in = new DataInputStream(source);
        if (in.readInt() != MAGIC) throw new BadDump("not a table dump");
        if (in.readInt() != FORMAT) throw new BadDump("unknown dump format");
        if (in.readInt() > sql.userVersion()) throw new BadDump("made by a newer version");
        Map<String, Table> known = new HashMap<>();
        for (Table t : tables) known.put(t.name, t);
        try {
            return sql.inTransaction(() -> {
                try {
                    long added = 0;
                    for (int next; (next = in.readByte()) != 'Z'; ) {
                        if (next != 'T') throw new BadDump("damaged");
                        added += table(sql, known.get(in.readUTF()), in);
                    }
                    return added;
                } catch (IOException e) {
                    throw new UncheckedIOException(e); // rolls the whole database back
                }
            });
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    private static long table(Sql sql, Table t, DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 1 || n > 200) throw new BadDump("damaged");
        List<String> columns = new ArrayList<>();
        for (int i = 0; i < n; i++) columns.add(in.readUTF());
        // Columns this version doesn't have (any more) are read and left out.
        Set<String> here = t == null ? new HashSet<>() : new HashSet<>(columns(sql, t.name));
        List<String> used = new ArrayList<>();
        for (String c : columns) if (here.contains(c) && !t.omitted.contains(c)) used.add(c);
        boolean usable = t != null && used.containsAll(t.key) && used.containsAll(t.scope);
        String insert = null;
        if (usable) {
            StringBuilder names = new StringBuilder(), marks = new StringBuilder();
            for (String c : used) {
                names.append(names.length() == 0 ? "" : ",").append(quote(c));
                marks.append(marks.length() == 0 ? "?" : ",?");
            }
            insert = "INSERT OR IGNORE INTO " + quote(t.name) + "(" + names + ") SELECT " + marks;
            if (!t.key.isEmpty()) insert += " WHERE NOT EXISTS (SELECT 1 FROM " + quote(t.name) + " WHERE " + same(t.key) + ")";
        }
        Map<List<Object>, Boolean> taken = new HashMap<>();
        Map<List<Object>, Long> parents = new HashMap<>();
        long added = 0;
        for (int next; (next = in.readByte()) != 'E'; ) {
            if (next != 'R') throw new BadDump("damaged");
            Map<String, Object> row = new LinkedHashMap<>();
            for (String c : columns) row.put(c, value(in, true));
            if (!usable) continue;
            boolean complete = true;
            for (Map.Entry<String, Ref> ref : t.refs.entrySet()) {
                Object natural = row.get(ref.getKey());
                if (natural == null) continue;
                Long id = natural instanceof List<?> list ? parent(sql, ref.getValue(), new ArrayList<>(list), parents) : null;
                if (id == null) { complete = false; break; }
                row.put(ref.getKey(), id);
            }
            if (!complete) continue;
            for (Map.Entry<String, UnaryOperator<Object>> fix : t.fixes.entrySet()) {
                if (row.get(fix.getKey()) != null) row.put(fix.getKey(), fix.getValue().apply(row.get(fix.getKey())));
            }
            if (!t.scope.isEmpty()) {
                List<Object> scope = pick(row, t.scope);
                Boolean had = taken.get(scope);
                if (had == null) taken.put(scope, had = exists(sql, t.name, t.scope, scope));
                if (had) continue;
            }
            List<Object> args = pick(row, used);
            args.addAll(pick(row, t.key));
            if (sql.insert(insert, args.toArray()) >= 0) added++;
            else complete(sql, t, used, row);
        }
        return added;
    }

    private static List<Object> pick(Map<String, Object> row, List<String> columns) {
        List<Object> out = new ArrayList<>();
        for (String c : columns) out.add(row.get(c));
        return out;
    }

    private static String same(List<String> columns) {
        StringBuilder out = new StringBuilder();
        for (String c : columns) out.append(out.length() == 0 ? "" : " AND ").append(quote(c)).append(" IS ?");
        return out.toString();
    }

    private static boolean exists(Sql sql, String table, List<String> columns, List<Object> values) {
        // Bound as text by Android's query; the columns are compared by their own type.
        StringBuilder where = new StringBuilder();
        List<Object> args = new ArrayList<>();
        for (int i = 0; i < columns.size(); i++) {
            where.append(i == 0 ? "" : " AND ").append(quote(columns.get(i)));
            if (values.get(i) == null) where.append(" IS NULL");
            else { where.append("=?"); args.add(values.get(i)); }
        }
        return !sql.query("SELECT 1 AS x FROM " + quote(table) + " WHERE " + where + " LIMIT 1", args.toArray()).isEmpty();
    }

    private static Long parent(Sql sql, Ref ref, List<Object> natural, Map<List<Object>, Long> known) {
        if (natural.size() != ref.natural.size() || natural.contains(null)) return null;
        if (known.containsKey(natural)) return known.get(natural);
        StringBuilder where = new StringBuilder();
        for (String c : ref.natural) where.append(where.length() == 0 ? "" : " AND ").append(quote(c)).append("=?");
        List<Map<String, Object>> found = sql.query("SELECT id FROM " + quote(ref.parent) + " WHERE " + where + " LIMIT 1",
                natural.toArray());
        Long id = found.isEmpty() ? null : Sql.Rows.getLong(found.get(0), "id");
        known.put(natural, id);
        return id;
    }

    /** The phone has this row: only what is empty there, or may grow, is taken over. */
    private static void complete(Sql sql, Table t, List<String> used, Map<String, Object> row) {
        List<String> by = t.matching();
        if (by.isEmpty() || !used.containsAll(by)) return;
        for (Object v : pick(row, by)) if (v == null || "".equals(v)) return; // can't tell which row
        StringBuilder set = new StringBuilder();
        List<Object> args = new ArrayList<>();
        for (List<String> group : Arrays.asList(t.fill, t.min, t.max)) {
            for (String c : group) {
                Object v = used.contains(c) ? row.get(c) : null;
                if (v == null) continue;
                String how = group == t.fill ? "COALESCE" : group == t.min ? "MIN" : "MAX";
                set.append(set.length() == 0 ? "" : ",").append(quote(c)).append('=').append(how)
                        .append('(').append(quote(c)).append(",?)");
                args.add(v);
            }
        }
        if (args.isEmpty()) return;
        args.addAll(pick(row, by));
        sql.update("UPDATE " + quote(t.name) + " SET " + set + " WHERE " + same(by), args.toArray());
    }

    private static Object value(DataInputStream in, boolean top) throws IOException {
        int type = in.readByte();
        switch (type) {
            case 0: return null;
            case 1: return in.readLong();
            case 2: return in.readDouble();
            case 3: case 4: {
                int length = in.readInt();
                if (length < 0 || length > MAX_CELL) throw new BadDump("damaged");
                byte[] bytes = new byte[length];
                in.readFully(bytes);
                return type == 4 ? bytes : new String(bytes, StandardCharsets.UTF_8);
            }
            case 5: {
                if (!top) throw new BadDump("damaged");
                int n = in.readByte();
                List<Object> out = new ArrayList<>();
                for (int i = 0; i < n; i++) out.add(value(in, false));
                return out;
            }
            default: throw new BadDump("damaged");
        }
    }
}
