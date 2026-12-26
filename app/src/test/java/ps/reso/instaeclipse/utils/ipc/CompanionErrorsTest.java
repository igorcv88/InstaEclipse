package ps.reso.instaeclipse.utils.ipc;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import ps.reso.instaeclipse.R;

/** The bridge's error codes stay English for the callers; the user sees a plain translated message. */
public class CompanionErrorsTest {

    @Test public void connectionProblemsSayWhatToDo() {
        for (String code : new String[]{"Companion connection timed out", "Companion connection unavailable",
                "Companion connection closed", "Companion unavailable", "Companion disconnected"})
            assertEquals(code, R.string.qa_companion_unreachable, CompanionErrors.messageRes(code));
    }

    @Test public void everyOtherCodeHasItsOwnMessage() {
        assertEquals(R.string.qa_companion_busy, CompanionErrors.messageRes("Companion is busy; try again"));
        assertEquals(R.string.qa_companion_failed, CompanionErrors.messageRes("Companion request failed"));
        assertEquals(R.string.qa_companion_failed, CompanionErrors.messageRes("Companion launch failed; try again from the current screen"));
        assertEquals(R.string.qa_companion_denied, CompanionErrors.messageRes("Companion request denied"));
        assertEquals(R.string.qa_companion_open_screen, CompanionErrors.messageRes("Open this action from the current screen"));
        assertEquals(R.string.qa_companion_bad_request, CompanionErrors.messageRes("Invalid download request"));
        assertEquals(R.string.qa_companion_bad_request, CompanionErrors.messageRes("Invalid or oversized download request"));
    }

    @Test public void textThatIsAlreadyForTheUserIsKept() {
        assertEquals(0, CompanionErrors.messageRes(null));
        assertEquals(0, CompanionErrors.messageRes("Patched with the public key: approve it in InstaEclipse"));
        assertEquals(null, CompanionErrors.userMessage(null, null));
        assertEquals("anything", CompanionErrors.userMessage(null, "anything"));
    }
}
