package com.example

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.media3.common.PlaybackException
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppLanguage
import com.example.data.local.AppThemeMode
import com.example.player.ExternalVideoErrorReason
import com.example.player.ExternalVideoIntentResolver
import com.example.player.ExternalVideoResolveResult
import com.example.player.StreamPlaybackHelper
import com.example.ui.PreviewMediaTarget
import com.example.ui.components.VideoPreviewDialog
import com.example.ui.theme.SafiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExternalVideoPlayerRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun manifest_resolvesShareAndViewIntents_forMp4MkvAndWebm() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm: PackageManager = context.packageManager

        val sendMimes = listOf("video/*", "video/mp4", "video/x-matroska", "application/x-matroska", "video/webm")
        sendMimes.forEach { mime ->
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, Uri.parse("content://media/external/video/media/101"))
            }
            val resolved = pm.queryIntentActivities(sendIntent, PackageManager.MATCH_DEFAULT_ONLY)
            assertTrue(
                "Expected MainActivity to handle ACTION_SEND with mimeType=$mime",
                resolved.any { it.activityInfo.name.endsWith("MainActivity") }
            )
        }

        val viewCases = listOf(
            "content://media/external/video/media/102" to "video/mp4",
            "content://com.android.providers.media.documents/document/video%3A103" to "video/x-matroska",
            "content://com.android.providers.media.documents/document/video%3A104" to "application/x-matroska",
            "content://media/external/video/media/105" to "video/webm",
            "file:///sdcard/Movies/clip.mkv" to "video/x-matroska"
        )
        viewCases.forEach { (uriStr, mime) ->
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(uriStr), mime)
            }
            val resolved = pm.queryIntentActivities(viewIntent, PackageManager.MATCH_DEFAULT_ONLY)
            assertTrue(
                "Expected MainActivity to handle ACTION_VIEW for uri=$uriStr mime=$mime",
                resolved.any { it.activityInfo.name.endsWith("MainActivity") }
            )
        }

        // Preserve social link sharing via text/plain
        val shareLink = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "https://www.tiktok.com/@vidox/video/123456")
        }
        val linkResolved = pm.queryIntentActivities(shareLink, PackageManager.MATCH_DEFAULT_ONLY)
        assertTrue(linkResolved.any { it.activityInfo.name.endsWith("MainActivity") })

        // Verify no broad modern storage permissions were added
        val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val permissions = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(!permissions.contains("android.permission.READ_MEDIA_VIDEO"))
        assertTrue(!permissions.contains("android.permission.READ_MEDIA_IMAGES"))
        assertTrue(!permissions.contains("android.permission.MANAGE_EXTERNAL_STORAGE"))
    }

    @Test
    fun resolver_handlesMp4MkvWebm_viaContentResolverAndClipData_andIgnoresTextLinks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shadowResolver = shadowOf(context.contentResolver)

        // 1. text/plain link intent must remain ignored by video resolver
        val textIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "https://www.instagram.com/reel/abc/")
        }
        assertEquals(ExternalVideoResolveResult.Ignored, ExternalVideoIntentResolver.resolve(context, textIntent))

        // 2. ACTION_SEND MP4 via EXTRA_STREAM
        val mp4Uri = Uri.parse("content://com.example.gallery/videos/1")
        shadowResolver.registerInputStream(mp4Uri, "fake".byteInputStream())
        val mp4Intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, mp4Uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val mp4Result = ExternalVideoIntentResolver.resolve(context, mp4Intent) as ExternalVideoResolveResult.Success
        assertEquals(mp4Uri, mp4Result.request.uri)
        assertEquals("video/mp4", mp4Result.request.mimeType)

        // 3. ACTION_VIEW MKV via content:// with application/x-matroska normalized to video/x-matroska
        val mkvUri = Uri.parse("content://com.example.files/doc/video%3A2")
        val mkvIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(mkvUri, "application/x-matroska")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        val mkvResult = ExternalVideoIntentResolver.resolve(context, mkvIntent) as ExternalVideoResolveResult.Success
        assertEquals("video/x-matroska", mkvResult.request.mimeType)

        // 4. ACTION_SEND WebM via ClipData fallback when EXTRA_STREAM is absent
        val webmUri = Uri.parse("content://com.example.gallery/videos/sample.webm")
        val webmIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/*"
            clipData = ClipData.newRawUri("sample.webm", webmUri)
        }
        val webmResult = ExternalVideoIntentResolver.resolve(context, webmIntent) as ExternalVideoResolveResult.Success
        assertEquals(webmUri, webmResult.request.uri)
        assertEquals("video/webm", webmResult.request.mimeType)

        // 5. Unsupported non-video format yields structured Error instead of crashing
        val pdfIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse("content://com.example.files/doc.pdf"), "application/pdf")
        }
        val pdfResult = ExternalVideoIntentResolver.resolve(context, pdfIntent) as ExternalVideoResolveResult.Error
        assertEquals(ExternalVideoErrorReason.UNSUPPORTED_FORMAT, pdfResult.reason)

        // 6. Private internal file:// URI is blocked for security
        val secretFile = File(context.filesDir, "vault_secret.mp4").apply { writeText("secret") }
        try {
            val privateIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.fromFile(secretFile), "video/mp4")
            }
            val blocked = ExternalVideoIntentResolver.resolve(context, privateIntent) as ExternalVideoResolveResult.Error
            assertEquals(ExternalVideoErrorReason.INVALID_OR_BLOCKED_URI, blocked.reason)
        } finally {
            secretFile.delete()
        }

        // 7. Missing file:// video returns readable error instead of throwing
        val missingFile = File(context.getExternalFilesDir(null) ?: context.cacheDir, "does_not_exist.mp4")
        val missingIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.fromFile(missingFile), "video/mp4")
        }
        val missingRes = ExternalVideoIntentResolver.resolve(context, missingIntent) as ExternalVideoResolveResult.Error
        assertEquals(ExternalVideoErrorReason.UNREADABLE_OR_PERMISSION_DENIED, missingRes.reason)

        // 8. Querying OpenableColumns.DISPLAY_NAME doesn't crash and resolves display title
        val namedUri = Uri.parse("content://com.example.provider/item/99")
        val provider = org.robolectric.Robolectric.setupContentProvider(
            NamedVideoContentProvider::class.java,
            "com.example.provider"
        )
        assertNotNull(provider)
        val namedIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(namedUri, "video/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val namedResult = ExternalVideoIntentResolver.resolve(context, namedIntent) as ExternalVideoResolveResult.Success
        assertEquals("Holiday_Clip.mkv", namedResult.request.title)
        assertEquals("video/x-matroska", namedResult.request.mimeType)
    }

    class NamedVideoContentProvider : android.content.ContentProvider() {
        override fun onCreate(): Boolean = true
        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ) = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply {
            addRow(arrayOf("Holiday_Clip.mkv"))
        }
        override fun getType(uri: Uri): String = "application/x-matroska"
        override fun insert(uri: Uri, values: android.content.ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: android.content.ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }

    @Test
    fun streamPlaybackHelper_setsMimeTypeAndClassifiesUnsupportedFormatErrors() {
        val mkvItem = StreamPlaybackHelper.buildMediaItem(
            uri = Uri.parse("content://media/external/video/media/50"),
            title = "movie.mkv",
            mimeType = "application/x-matroska"
        )
        assertEquals("video/x-matroska", mkvItem.localConfiguration?.mimeType)

        val webmItem = StreamPlaybackHelper.buildMediaItem(
            uri = Uri.parse("content://media/external/video/media/51"),
            title = "clip.webm",
            mimeType = null
        )
        assertEquals("video/webm", webmItem.localConfiguration?.mimeType)

        val unsupportedErr = PlaybackException(
            "Unsupported container",
            null,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
        )
        assertTrue(
            StreamPlaybackHelper.classifyPlaybackError(unsupportedErr, isArabic = true, isExternalMedia = true)
                .contains("غير مدعوم")
        )
        assertTrue(
            StreamPlaybackHelper.classifyPlaybackError(unsupportedErr, isArabic = false, isExternalMedia = true)
                .contains("not supported")
        )

        val permErr = PlaybackException(
            "Permission denied",
            null,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION
        )
        assertTrue(
            StreamPlaybackHelper.classifyPlaybackError(permErr, isArabic = true, isExternalMedia = true)
                .contains("صلاحية")
        )
        assertNull(StreamPlaybackHelper.extractHttpResponseCode(unsupportedErr))
    }

    @Test
    fun videoPreviewDialog_opensExternalMediaFullscreen_andMinimizesToDeviceVideoPopup() {
        val target = PreviewMediaTarget.ExternalMedia(
            uriString = "content://media/external/video/media/777",
            title = "GalleryClip.mp4",
            mimeType = "video/mp4"
        )

        composeTestRule.setContent {
            SafiTheme(themeMode = AppThemeMode.DARK, language = AppLanguage.ARABIC) {
                VideoPreviewDialog(
                    target = target,
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Launches straight into VIDOX existing expanded player overlay
        composeTestRule.onNodeWithTag("expanded_player_bottom_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_play_pause_button").assertIsDisplayed()

        // Returning to compact popup shows the neutral Device Video badge and share/external buttons
        composeTestRule.onNodeWithTag("player_back_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("external_video_source_badge").assertIsDisplayed()
        composeTestRule.onNodeWithText("فيديو من الجهاز").assertIsDisplayed()
        composeTestRule.onNodeWithText("GalleryClip.mp4").assertIsDisplayed()
        composeTestRule.onNodeWithTag("preview_share_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("preview_open_external_button").performScrollTo().assertIsDisplayed()
    }
}
