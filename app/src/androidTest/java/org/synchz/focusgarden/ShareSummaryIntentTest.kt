package org.synchz.focusgarden

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.synchz.focusgarden.feature.history.R
import org.synchz.focusgarden.feature.history.ShareSummary

/**
 * The Share summary button hands plain text to the system chooser: an `ACTION_CHOOSER` around an
 * `ACTION_SEND` of type text/plain with the subject and the summary text, and nothing else (no
 * stream, no data URI, no URI permission grant). Built with the app's real resources.
 */
@RunWith(AndroidJUnit4::class)
class ShareSummaryIntentTest {

    private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
    private val summary = "Focus Garden summary\nAll time: 3 sessions, 1 h 15 min"

    @Suppress("DEPRECATION") // getParcelableExtra(String, Class) needs API 33; minSdk is 26.
    private fun Intent.wrapped(): Intent? = getParcelableExtra(Intent.EXTRA_INTENT)

    @Test
    fun theChooserWrapsAPlainTextSendWithTheSubjectAndTheSummary() {
        val chooser = ShareSummary.chooserIntent(summary, resources)

        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertEquals(
            resources.getString(R.string.history_share_chooser_title),
            chooser.getCharSequenceExtra(Intent.EXTRA_TITLE)?.toString(),
        )
        val send = chooser.wrapped()
        assertNotNull("the chooser wraps no intent", send)
        send!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
        assertEquals(summary, send.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals(resources.getString(R.string.history_share_subject), send.getStringExtra(Intent.EXTRA_SUBJECT))
    }

    @Test
    fun theSendIntentCarriesNoStreamDataOrUriGrant() {
        val send = checkNotNull(ShareSummary.chooserIntent(summary, resources).wrapped())

        assertNull(send.data)
        assertFalse(send.hasExtra(Intent.EXTRA_STREAM))
        assertEquals(0, send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
        assertEquals(0, send.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        assertNull(send.component)
    }
}
