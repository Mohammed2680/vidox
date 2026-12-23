package com.example.ui.theme

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Unified rounded icon system for VIDOX.
 * Uses Material Rounded icons consistently across actions, controls, headers, and status
 * indicators, paired with matching Outlined icons for unselected navigation destinations.
 */
object VidoxIcons {
    // Primary Navigation
    val NavHomeActive: ImageVector = Icons.Rounded.Home
    val NavHomeInactive: ImageVector = Icons.Outlined.Home
    val NavDownloadsActive: ImageVector = Icons.Rounded.CloudDownload
    val NavDownloadsInactive: ImageVector = Icons.Outlined.CloudDownload
    val NavLibraryActive: ImageVector = Icons.Rounded.VideoLibrary
    val NavLibraryInactive: ImageVector = Icons.Outlined.VideoLibrary
    val NavSettingsActive: ImageVector = Icons.Rounded.Settings
    val NavSettingsInactive: ImageVector = Icons.Outlined.Settings

    // Core Actions
    val Download: ImageVector = Icons.Rounded.Download
    val DownloadDone: ImageVector = Icons.Rounded.DownloadDone
    val Paste: ImageVector = Icons.Rounded.ContentPaste
    val Copy: ImageVector = Icons.Rounded.ContentCopy
    val Link: ImageVector = Icons.Rounded.Link
    val OpenExternal: ImageVector = Icons.Rounded.OpenInBrowser
    val Share: ImageVector = Icons.Rounded.Share
    val Refresh: ImageVector = Icons.Rounded.Refresh
    val Close: ImageVector = Icons.Rounded.Close
    val Search: ImageVector = Icons.Rounded.Search
    val SearchOff: ImageVector = Icons.Rounded.SearchOff
    val Delete: ImageVector = Icons.Rounded.DeleteOutline
    val DeleteOutlinedNav: ImageVector = Icons.Outlined.Delete
    val DeleteSweep: ImageVector = Icons.Rounded.DeleteSweep
    val DeleteForever: ImageVector = Icons.Rounded.DeleteForever
    val Restore: ImageVector = Icons.Rounded.RestoreFromTrash
    val MultiSelect: ImageVector = Icons.Rounded.CheckBox
    val Sort: ImageVector = Icons.AutoMirrored.Rounded.Sort
    val ViewGrid: ImageVector = Icons.Rounded.GridView
    val ViewList: ImageVector = Icons.AutoMirrored.Rounded.ViewList
    val MoveFolder: ImageVector = Icons.AutoMirrored.Rounded.DriveFileMove
    val MoveFolderOutlined: ImageVector = Icons.AutoMirrored.Outlined.DriveFileMove
    val Back: ImageVector = Icons.AutoMirrored.Rounded.ArrowBack
    val ChevronEnd: ImageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight
    val ChevronDown: ImageVector = Icons.Rounded.KeyboardArrowDown
    val Info: ImageVector = Icons.Rounded.Info
    val InfoOutlined: ImageVector = Icons.Outlined.Info
    val Tune: ImageVector = Icons.Rounded.Tune

    // Media Types & Playback
    val Video: ImageVector = Icons.Rounded.Movie
    val Image: ImageVector = Icons.Rounded.Image
    val Audio: ImageVector = Icons.Rounded.AudioFile
    val Play: ImageVector = Icons.Rounded.PlayArrow
    val Pause: ImageVector = Icons.Rounded.Pause
    val SkipPrevious: ImageVector = Icons.Rounded.SkipPrevious
    val SkipNext: ImageVector = Icons.Rounded.SkipNext
    val Forward10: ImageVector = Icons.Rounded.Forward10
    val Replay10: ImageVector = Icons.Rounded.Replay10
    val FastForward: ImageVector = Icons.Rounded.FastForward
    val FastRewind: ImageVector = Icons.Rounded.FastRewind
    val Repeat: ImageVector = Icons.Rounded.Repeat
    val RepeatOne: ImageVector = Icons.Rounded.RepeatOne
    val StatusSaver: ImageVector = Icons.Rounded.Timelapse
    val Speed: ImageVector = Icons.Rounded.Speed
    val VolumeUp: ImageVector = Icons.AutoMirrored.Rounded.VolumeUp
    val VolumeDown: ImageVector = Icons.AutoMirrored.Rounded.VolumeDown
    val VolumeOff: ImageVector = Icons.AutoMirrored.Rounded.VolumeOff
    val Fullscreen: ImageVector = Icons.Rounded.Fullscreen
    val FullscreenExit: ImageVector = Icons.Rounded.FullscreenExit
    val CloseFullscreen: ImageVector = Icons.Rounded.CloseFullscreen
    val MoreVert: ImageVector = Icons.Rounded.MoreVert
    val Pip: ImageVector = Icons.Rounded.PictureInPictureAlt
    val ScreenRotation: ImageVector = Icons.Rounded.ScreenRotation
    val Headphones: ImageVector = Icons.Rounded.Headphones
    val Quality: ImageVector = Icons.Rounded.HighQuality
    val Edit: ImageVector = Icons.Rounded.Edit
    val Wifi: ImageVector = Icons.Rounded.Wifi
    val Warning: ImageVector = Icons.Rounded.WarningAmber

    // Favorites, Security & Organization
    val FavoriteFilled: ImageVector = Icons.Rounded.Favorite
    val FavoriteOutline: ImageVector = Icons.Rounded.FavoriteBorder
    val FavoriteInactive: ImageVector = Icons.Outlined.FavoriteBorder
    val Lock: ImageVector = Icons.Rounded.Lock
    val LockOutlined: ImageVector = Icons.Outlined.Lock
    val LockOpen: ImageVector = Icons.Rounded.LockOpen
    val Shield: ImageVector = Icons.Rounded.Shield
    val Verified: ImageVector = Icons.Rounded.VerifiedUser
    val Blocked: ImageVector = Icons.Rounded.GppBad
    val Folder: ImageVector = Icons.Rounded.Folder
    val FolderOutlined: ImageVector = Icons.Outlined.Folder
    val FolderOpen: ImageVector = Icons.Rounded.FolderOpen
    val FolderCopy: ImageVector = Icons.Rounded.FolderCopy
    val Storage: ImageVector = Icons.Rounded.Storage
    val History: ImageVector = Icons.Rounded.History
    val Palette: ImageVector = Icons.Rounded.Palette
    val Language: ImageVector = Icons.Rounded.Language

    // Status Indicators
    val CheckCircle: ImageVector = Icons.Rounded.CheckCircle
    val RadioUnchecked: ImageVector = Icons.Rounded.RadioButtonUnchecked
    val Error: ImageVector = Icons.Rounded.ErrorOutline
    val Pending: ImageVector = Icons.Rounded.Schedule

    // Music Player & DSP
    val Add: ImageVector = Icons.Rounded.Add
    val Album: ImageVector = Icons.Rounded.Album
    val Equalizer: ImageVector = Icons.Rounded.Equalizer
    val GraphicEq: ImageVector = Icons.Rounded.GraphicEq
    val LibraryMusic: ImageVector = Icons.Rounded.LibraryMusic
    val MusicNote: ImageVector = Icons.Rounded.MusicNote
    val Shuffle: ImageVector = Icons.Rounded.Shuffle
    val QueueMusic: ImageVector = Icons.AutoMirrored.Rounded.QueueMusic
    val PlaylistAdd: ImageVector = Icons.AutoMirrored.Rounded.PlaylistAdd
    val CreateNewFolder: ImageVector = Icons.Rounded.CreateNewFolder
    val Bedtime: ImageVector = Icons.Rounded.Bedtime
    val Timer: ImageVector = Icons.Rounded.Timer
    val Email: ImageVector = Icons.Rounded.Email
    val Policy: ImageVector = Icons.Rounded.Policy
}
