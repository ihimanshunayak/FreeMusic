package com.ihimanshunayak.freemusic

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ihimanshunayak.freemusic.data.model.Account
import com.ihimanshunayak.freemusic.data.profile.ProfileStats
import com.ihimanshunayak.freemusic.data.profile.ProfileTopSong
import com.ihimanshunayak.freemusic.ui.screens.AccountAndScrobblingScreen
import com.ihimanshunayak.freemusic.ui.theme.FreeMusicTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Exercises the signed-in branch that a guest-only emulator cannot reach. */
@RunWith(AndroidJUnit4::class)
class ProfileScreenRenderTest {
    @Test
    fun signedInProfileComposesWithoutCrashing() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val avatarFile = File(instrumentation.targetContext.cacheDir, "profile-render-test.png")
        Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(124, 76, 182))
            avatarFile.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
            recycle()
        }
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as MainActivity

        instrumentation.runOnMainSync {
            activity.setContent {
                FreeMusicTheme(darkTheme = true) {
                    AccountAndScrobblingScreen(
                        signedIn = true,
                        account = Account(
                            name = "Profile Test User",
                            email = "profile-test@example.invalid",
                            thumbnailUrl = Uri.fromFile(avatarFile).toString(),
                        ),
                        channelName = "Test Channel",
                        stats = ProfileStats(
                            hoursListened = 42,
                            tracksPlayed = 180,
                            playlists = 3,
                            sources = 2,
                            streak = 4,
                            topSongs = listOf(
                                ProfileTopSong("song-1", "Test Song", "Test Artist", null, 8),
                            ),
                        ),
                        onSignIn = {},
                        onSwitchChannel = {},
                        onSignOut = {},
                        onEditProfile = {},
                        onOpenListenBrainzLogin = {},
                        onOpenLastfmLogin = {},
                        onOpenDiscord = {},
                        contentPadding = PaddingValues(0.dp),
                    )
                }
            }
        }
        instrumentation.waitForIdleSync()
        // Let Coil decode the avatar and the palette effect finish as well.
        Thread.sleep(1_500)
        instrumentation.runOnMainSync {
            assertTrue("Profile window is not visible", activity.window.decorView.isShown)
            assertFalse("Profile Activity was destroyed", activity.isDestroyed)
            activity.finish()
        }
        avatarFile.delete()
    }
}
