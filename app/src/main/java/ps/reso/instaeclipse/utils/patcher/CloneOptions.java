package ps.reso.instaeclipse.utils.patcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.ui.kit.Row;
import ps.reso.instaeclipse.ui.kit.RowGroup;
import ps.reso.instaeclipse.ui.kit.Ui;

/**
 * The "Install as a separate app" rows on the Options page: the switch, one line on what a copy
 * can't do, and (while on) the package name and the name on the home screen. What is typed is
 * kept in the patcher prefs at once; the screen checks it and says what is wrong under the field.
 */
final class CloneOptions {
    private static final int LABEL_MAX = 50;

    final Row toggle;
    private final LinearLayout fields;
    private final TextInputLayout pkgField, labelField;
    private final TextInputEditText pkgText, labelText;
    private final SharedPreferences prefs;
    private final Runnable changed;
    /** Set while the screen fills the fields, so that isn't taken for typing. */
    private boolean filling;

    /** @param changed runs after the switch moved or a field changed (prefs already written) */
    CloneOptions(@NonNull RowGroup group, @NonNull SharedPreferences prefs, @NonNull Runnable changed) {
        Context ctx = group.getContext();
        this.prefs = prefs;
        this.changed = changed;
        toggle = new Row(ctx).title(R.string.patch_clone).support(R.string.patch_clone_sub)
                .toggle(CloneChoice.on(prefs), on -> {
                    prefs.edit().putBoolean(CloneChoice.KEY_ON, on).apply();
                    showFields(on);
                    changed.run();
                });
        group.addView(toggle);

        TextView limits = Ui.text(ctx, R.style.TextAppearance_IE_M3_Support, ctx.getString(R.string.patch_clone_limits)
                + " " + ctx.getString(R.string.patch_clone_root));
        int p = Ui.dp(ctx, 16);
        limits.setPadding(p, Ui.dp(ctx, 12), p, Ui.dp(ctx, 12));
        group.addView(limits, Ui.matchWrap());

        fields = new LinearLayout(ctx);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(p, Ui.dp(ctx, 12), p, Ui.dp(ctx, 8));

        pkgField = new TextInputLayout(ctx);
        pkgField.setHint(ctx.getString(R.string.patch_clone_pkg));
        pkgText = new TextInputEditText(pkgField.getContext());
        pkgText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        pkgText.setSingleLine(true);
        // A package name reads left to right in every language.
        pkgText.setTextDirection(View.TEXT_DIRECTION_LTR);
        pkgText.setFilters(new InputFilter[]{new InputFilter.LengthFilter(255)});
        pkgField.addView(pkgText);
        fields.addView(pkgField, Ui.matchWrap());

        labelField = new TextInputLayout(ctx);
        labelField.setHint(ctx.getString(R.string.patch_clone_label));
        labelField.setPlaceholderText(ctx.getString(R.string.patch_clone_label_hint));
        labelField.setHelperText(ctx.getString(R.string.patch_clone_label_sub));
        labelText = new TextInputEditText(labelField.getContext());
        labelText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        labelText.setSingleLine(true);
        labelText.setFilters(new InputFilter[]{new InputFilter.LengthFilter(LABEL_MAX)});
        labelField.addView(labelText);
        LinearLayout.LayoutParams llp = Ui.matchWrap();
        llp.topMargin = Ui.dp(ctx, 12);
        fields.addView(labelField, llp);
        group.addView(fields, Ui.matchWrap());

        filling = true;
        pkgText.setText(CloneChoice.pkg(prefs));
        labelText.setText(CloneChoice.label(prefs));
        filling = false;
        pkgText.addTextChangedListener(watch(CloneChoice.KEY_PKG));
        labelText.addTextChangedListener(watch(CloneChoice.KEY_LABEL));
        showFields(CloneChoice.on(prefs));
    }

    private TextWatcher watch(String key) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                if (filling) return;
                prefs.edit().putString(key, CloneChoice.clean(s)).apply();
                changed.run();
            }
        };
    }

    private void showFields(boolean on) {
        fields.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    /** The switch and the fields as the prefs say now (another screen may have set them). */
    void sync() {
        boolean on = CloneChoice.on(prefs);
        if (toggle.isChecked() != on) toggle.setChecked(on);
        showFields(on);
        fill(pkgText, CloneChoice.pkg(prefs));
        fill(labelText, CloneChoice.label(prefs));
    }

    /** Puts a suggested name in an empty field (and the prefs). */
    void suggest(@Nullable String pkg) {
        if (pkg == null || !CloneChoice.pkg(prefs).isEmpty()) return;
        prefs.edit().putString(CloneChoice.KEY_PKG, pkg).apply();
        fill(pkgText, pkg);
    }

    private void fill(TextInputEditText field, String value) {
        if (CloneChoice.clean(field.getText()).equals(value)) return;
        filling = true;
        field.setText(value);
        filling = false;
    }

    /** What is wrong with the name (0: nothing), or that it updates the copy of ours with it. */
    void verdict(@StringRes int problem, boolean updates) {
        Context ctx = pkgField.getContext();
        if (problem != 0) {
            pkgField.setError(ctx.getString(problem));
            pkgField.setHelperText(null);
        } else {
            pkgField.setError(null);
            pkgField.setHelperText(updates ? ctx.getString(R.string.patch_clone_update) : null);
        }
    }

    void setEnabled(boolean enabled) {
        toggle.setEnabled(enabled);
        pkgField.setEnabled(enabled);
        labelField.setEnabled(enabled);
    }
}
