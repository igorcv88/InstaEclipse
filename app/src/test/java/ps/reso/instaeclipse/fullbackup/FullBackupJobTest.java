package ps.reso.instaeclipse.fullbackup;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Application;
import android.net.Uri;
import android.os.Bundle;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.nio.file.Files;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.analyzer.AnalyzerStore;
import ps.reso.instaeclipse.library.android.MediaLibraryRuntime;
import ps.reso.instaeclipse.library.android.MessageMirrorRuntime;
import ps.reso.instaeclipse.mediacenter.MediaIndexDb;

/** A run from the button to its result, on a phone without Instagram; its half needs a real one. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class FullBackupJobTest {
    private Application app;
    private File picture, out;

    @Before public void open() throws Exception {
        app = ApplicationProvider.getApplicationContext();
        ReflectionHelpers.setStaticField(AnalyzerStore.class, "instance", null);
        ReflectionHelpers.setStaticField(MediaIndexDb.class, "instance", null);
        ReflectionHelpers.setStaticField(MessageMirrorRuntime.class, "instance", null);
        ReflectionHelpers.setStaticField(MediaLibraryRuntime.class, "instance", null);
        FullBackupJob.reset();
        picture = new File(app.getFilesDir(), BackupStores.CHARACTER);
        Files.write(picture.toPath(), new byte[]{1, 2, 3});
        out = new File(app.getCacheDir(), "x.iebackup");
    }

    @After public void close() { FullBackupJob.reset(); }

    private FullBackupJob.State run(FullBackupJob.Kind kind, String password) {
        assertTrue(FullBackupJob.begin(app, kind, Uri.fromFile(out), password.toCharArray()));
        FullBackupJob.waiting().run();
        return FullBackupJob.state();
    }

    @Test public void createdCheckedAgreedToAndRestored() throws Exception {
        FullBackupJob.State made = run(FullBackupJob.Kind.BACKUP, "password 1");
        assertEquals(FullBackupJob.Error.NONE, made.error);
        assertEquals(FullBackupJob.Phase.DONE, made.phase);
        assertEquals(1, made.result.files);
        assertFalse(made.result.instagramExpected);
        assertEquals(out.length(), made.result.size);

        assertTrue(picture.delete());
        FullBackupJob.State wrong = run(FullBackupJob.Kind.CHECK, "password 2");
        assertEquals(FullBackupJob.Error.PASSWORD, wrong.error);
        assertFalse(FullBackupJob.confirmRestore(app));

        assertEquals(FullBackupJob.Phase.CONFIRM, run(FullBackupJob.Kind.CHECK, "password 1").phase);
        assertFalse("only looked at so far", picture.exists());
        assertTrue(FullBackupJob.confirmRestore(app));
        FullBackupJob.waiting().run();
        FullBackupJob.State back = FullBackupJob.state();
        assertEquals(FullBackupJob.Phase.DONE, back.phase);
        assertTrue(back.result.failed.toString(), back.result.failed.isEmpty());
        assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(picture.toPath()));
        assertTrue("a restore doesn't touch the backup", out.length() > 0);
    }

    @Test public void aCancelledBackupLeavesNoFileThatLooksLikeOne() {
        assertTrue(FullBackupJob.begin(app, FullBackupJob.Kind.BACKUP, Uri.fromFile(out), "password 1".toCharArray()));
        assertFalse("one at a time", FullBackupJob.begin(app, FullBackupJob.Kind.CHECK, Uri.fromFile(out), new char[1]));
        FullBackupJob.cancel();
        FullBackupJob.waiting().run();
        assertEquals(FullBackupJob.Error.CANCELLED, FullBackupJob.state().error);
        assertEquals(0, out.length());
    }

    @Test public void aStrangerGetsNothingFromTheProvider() {
        FullBackupProvider provider = Robolectric.setupContentProvider(FullBackupProvider.class, FullBackupProvider.AUTHORITY);
        FullBackupProvider.Session session = FullBackupProvider.expect("com.instagram.android", true);
        try {
            provider.openFile(FullBackupProvider.uri(session.id), "r");
            fail();
        } catch (SecurityException expected) {
        } catch (java.io.FileNotFoundException e) { fail(); }
        try {
            provider.call(FullBackupProvider.METHOD_DONE, session.id, new Bundle());
            fail();
        } catch (SecurityException expected) { }
        assertFalse(session.done.isDone());
        assertNull(provider.query(FullBackupProvider.uri(session.id), null, null, null, null));
        FullBackupProvider.forget(session);
    }

    @Test @Config(application = Application.class, qualifiers = "pt")
    public void theScreenOpens() {
        app.setTheme(R.style.Theme_InstaEclipse);
        try (var c = Robolectric.buildActivity(FullBackupActivity.class)) {
            c.setup();
            assertEquals("Backup completo", c.get().title());
        }
    }
}
