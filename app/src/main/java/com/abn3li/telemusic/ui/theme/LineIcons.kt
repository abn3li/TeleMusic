package com.abn3li.telemusic.ui.theme

import com.abn3li.telemusic.ui.nowplaying.PlayerIcons.circle
import com.abn3li.telemusic.ui.nowplaying.PlayerIcons.icon
import com.abn3li.telemusic.ui.nowplaying.PlayerIcons.lines
import com.abn3li.telemusic.ui.nowplaying.PlayerIcons.rect
import com.abn3li.telemusic.ui.nowplaying.PlayerIcons.solid

/** The icons of a song's menu, shown at 20 dp. */
internal val MenuIcons = LineIcons(20f)

/** The icons of the page menus and of the tiles in Settings, shown at 18 dp. */
internal val SmallIcons = LineIcons(18f)

/** The icons of the big tiles at the top of Settings, shown at 26 dp. */
internal val TileIcons = LineIcons(26f)

/** The quiet icon of a page with nothing in it, shown at 46 dp with a lighter line. */
internal val EmptyIcons = LineIcons(34f)

/**
 * The menus' and Settings' icons, drawn like the open player's ([com.abn3li.telemusic.ui.nowplaying.PlayerIcons]):
 * one 24-unit grid, rounded ends and joins, and lines about 1.9 dp thick at the size they're
 * [shownAt]. Each is built the first time it's shown.
 */
internal class LineIcons(private val shownAt: Float) {

    // ---- Song and collection menus ----
    val Select by lazy { icon("Select", lines("${circle(12f, 12f, 8.6f)} M8.4,12.2 L10.9,14.7 15.8,9.6", shownAt)) }
    val Play by lazy { icon("Play", solid("M7.6,5.2 L19,12 L7.6,18.8 Z", 2.2f)) }
    val PlayNext by lazy {
        icon("PlayNext", lines("M13.4,7.2 H20.4 M4,13.6 H20.4 M4,19.2 H13.6", shownAt),
            solid("M4.4,4 L9.8,7.2 L4.4,10.4 Z", 1.5f), mirrored = true)
    }
    val AddToPlaylist by lazy {
        icon("AddToPlaylist", lines("M3.8,6 H16.6 M3.8,11.6 H12.4 M3.8,17.2 H9.4 M16.8,12.4 V20.6 M12.7,16.5 H20.9", shownAt), mirrored = true)
    }
    val RemoveFromPlaylist by lazy {
        icon("RemoveFromPlaylist", lines("M3.8,6 H16.6 M3.8,11.6 H12.4 M3.8,17.2 H9.4 M14,13.8 L19.8,19.6 M19.8,13.8 L14,19.6", shownAt), mirrored = true)
    }
    val Queue by lazy {
        icon("Queue", lines("M9,6 H20.5 M9,12 H20.5 M9,18 H20.5", shownAt),
            solid(circle(4.6f, 6f, 1.35f)),
            solid(circle(4.6f, 12f, 1.35f)),
            solid(circle(4.6f, 18f, 1.35f)), mirrored = true)
    }
    val Shuffle by lazy {
        icon("Shuffle", lines("M3.5,16.5 H6.1 C8,16.5 9.1,15.7 10.1,14.2 L13.5,9.3 C14.5,7.8 15.6,7 17.5,7 H20.5 M18,4.6 " +
            "L20.5,7 18,9.4 M3.5,7.5 H6.1 C7.4,7.5 8.3,7.9 9.1,8.6 M14.6,15.4 C15.4,16.1 16.3,16.5 " +
            "17.6,16.5 H20.5 M18,14.1 L20.5,16.5 18,18.9", shownAt))
    }
    val Star by lazy {
        icon("Star", lines("M12,3.4 l2.6,5.3 5.8,.8 -4.2,4.1 1,5.8 L12,16.7 l-5.2,2.7 1,-5.8 -4.2,-4.1 5.8,-.8 Z", shownAt))
    }
    val StarFilled by lazy {
        icon("StarFilled", lines("M12,3.4 l2.6,5.3 5.8,.8 -4.2,4.1 1,5.8 L12,16.7 l-5.2,2.7 1,-5.8 -4.2,-4.1 5.8,-.8 Z", shownAt),
            solid("M12,3.4 l2.6,5.3 5.8,.8 -4.2,4.1 1,5.8 L12,16.7 l-5.2,2.7 1,-5.8 -4.2,-4.1 5.8,-.8 Z"))
    }
    val Download by lazy { icon("Download", lines("M12,4 V14.5 M7.5,10 L12,14.5 16.5,10 M5,19.5 H19", shownAt)) }
    val Downloaded by lazy { icon("Downloaded", lines("${circle(12f, 12f, 8.6f)} M8.4,12.2 L10.9,14.7 15.8,9.6", shownAt)) }
    val Share by lazy {
        icon("Share", lines("M12,3.8 V14.5 M8,7.6 L12,3.8 16,7.6 M8.6,10.6 H7.2 a2.2,2.2 0 0 0 -2.2,2.2 V18.4 a2.2,2.2 0 " +
            "0 0 2.2,2.2 H16.8 a2.2,2.2 0 0 0 2.2,-2.2 V12.8 a2.2,2.2 0 0 0 -2.2,-2.2 H15.4", shownAt))
    }
    val Edit by lazy {
        icon("Edit", lines("M4.4,19.6 L5.5,14.9 L15.6,4.8 a2.55,2.55 0 0 1 3.6,3.6 L9.1,18.5 Z M13.4,7 L17,10.6", shownAt))
    }
    val Artist by lazy {
        icon("Artist", lines("${rect(8.6f, 3.6f, 6.8f, 10.8f, 3.4f)} M5.2,11.6 a6.8,6.8 0 0 0 13.6,0 M12,18.4 V20.6", shownAt))
    }
    val Album by lazy { icon("Album", lines("${circle(12f, 12f, 8.6f)} ${circle(12f, 12f, 2.3f)}", shownAt)) }
    val Trash by lazy {
        icon("Trash", lines("M4.2,6.8 H19.8 M9,6.6 V5.4 a1.8,1.8 0 0 1 1.8,-1.8 H13.2 a1.8,1.8 0 0 1 1.8,1.8 V6.6 " +
            "M6.2,6.8 L7,18.4 a2.2,2.2 0 0 0 2.2,2 H14.8 a2.2,2.2 0 0 0 2.2,-2 L17.8,6.8 M12,11 V16.2", shownAt))
    }
    val NotInterested by lazy {
        icon("NotInterested", lines("M12,3.8 A8.2,8.2 0 1 1 12,20.2 A8.2,8.2 0 1 1 12,3.8 Z M6.2,6.2 L17.8,17.8", shownAt))
    }
    val AddToLibrary by lazy {
        icon("AddToLibrary", lines("${rect(3.8f, 3.8f, 16.4f, 16.4f, 4f)} M12,8.4 V15.6 M8.4,12 H15.6", shownAt))
    }
    val Check by lazy { icon("Check", lines("M5,12.6 L9.8,17.4 L19,7.2", shownAt)) }
    val Cancel by lazy { icon("Cancel", lines("M6.4,6.4 L17.6,17.6 M17.6,6.4 L6.4,17.6", shownAt)) }
    val Remove by lazy { icon("Remove", lines("${circle(12f, 12f, 8.6f)} M8.2,12 H15.8", shownAt)) }
    val Link by lazy {
        icon("Link", lines("M10.2,13.8 a4,4 0 0 0 5.7,0 l3,-3 a4,4 0 0 0 -5.7,-5.7 l-1.2,1.2 M13.8,10.2 a4,4 0 0 0 " +
            "-5.7,0 l-3,3 a4,4 0 0 0 5.7,5.7 l1.2,-1.2", shownAt))
    }
    val Open by lazy {
        icon("Open", lines("M13.6,4.2 H19.8 V10.4 M19.4,4.6 L11.6,12.4 M9.8,5.4 H7 a2.6,2.6 0 0 0 -2.6,2.6 V17 a2.6,2.6 " +
            "0 0 0 2.6,2.6 H16 a2.6,2.6 0 0 0 2.6,-2.6 V14.2", shownAt), mirrored = true)
    }
    val Bookmark by lazy {
        icon("Bookmark", lines("M6.4,6 a2.2,2.2 0 0 1 2.2,-2.2 H15.4 a2.2,2.2 0 0 1 2.2,2.2 V20 L12,16 L6.4,20 Z", shownAt))
    }
    val BookmarkFilled by lazy {
        icon("BookmarkFilled", lines("M6.4,6 a2.2,2.2 0 0 1 2.2,-2.2 H15.4 a2.2,2.2 0 0 1 2.2,2.2 V20 L12,16 L6.4,20 Z", shownAt),
            solid("M6.4,6 a2.2,2.2 0 0 1 2.2,-2.2 H15.4 a2.2,2.2 0 0 1 2.2,2.2 V20 L12,16 L6.4,20 Z"))
    }
    val Pin by lazy { icon("Pin", lines("M8.4,3.8 H15.6 M9.6,3.8 V9.6 L6.4,14.2 H17.6 L14.4,9.6 V3.8 M12,14.2 V20.4", shownAt)) }
    val Shown by lazy {
        icon("Shown", lines("M2.8,12 C5,7.7 8.2,5.6 12,5.6 C15.8,5.6 19,7.7 21.2,12 C19,16.3 15.8,18.4 12,18.4 C8.2,18.4 " +
            "5,16.3 2.8,12 Z ${circle(12f, 12f, 2.6f)}", shownAt))
    }
    val Hidden by lazy {
        icon("Hidden", lines("M2.8,12 C5,7.7 8.2,5.6 12,5.6 C15.8,5.6 19,7.7 21.2,12 C19,16.3 15.8,18.4 12,18.4 C8.2,18.4 " +
            "5,16.3 2.8,12 Z M4.4,3.8 L19.6,20.2", shownAt))
    }
    val Picture by lazy {
        icon("Picture", lines("${rect(3.6f, 4.4f, 16.8f, 15.2f, 3.2f)} M4.4,17 L8.9,12.7 L12.3,15.9 L15.6,12.8 L19.8,16.6", shownAt),
            solid(circle(15.4f, 8.9f, 1.5f)))
    }
    val Folder by lazy {
        icon("Folder", lines("M3.6,7.6 a2.4,2.4 0 0 1 2.4,-2.4 H9.2 L11.4,7.6 H18 a2.4,2.4 0 0 1 2.4,2.4 V16.8 a2.4,2.4 0 " +
            "0 1 -2.4,2.4 H6 a2.4,2.4 0 0 1 -2.4,-2.4 Z", shownAt))
    }
    val Person by lazy { icon("Person", lines("${circle(12f, 8f, 4.1f)} M4.6,20 a7.4,6.6 0 0 1 14.8,0", shownAt)) }
    val Follow by lazy {
        icon("Follow", lines("${circle(9.4f, 8f, 3.8f)} M2.9,19.6 a6.5,6.2 0 0 1 13,0 M18.6,7.4 V13.6 M15.5,10.5 H21.7", shownAt))
    }
    val Unfollow by lazy {
        icon("Unfollow", lines("${circle(9.4f, 8f, 3.8f)} M2.9,19.6 a6.5,6.2 0 0 1 13,0 M15.5,10.5 H21.7", shownAt))
    }

    // ---- Sorting ----
    val Reorder by lazy {
        icon("Reorder", lines("M8,19 V5.2 M4.4,8.6 L8,5 11.6,8.6 M16,5 V18.8 M12.4,15.4 L16,19 19.6,15.4", shownAt))
    }
    val Letters by lazy {
        icon("Letters", lines("M2.8,17 L7,6.8 L11.2,17 M4.2,13.8 H9.8 M14.6,7 H20.8 L14.6,16.8 H20.8", shownAt))
    }
    val Recent by lazy { icon("Recent", lines("${circle(12f, 12f, 8.6f)} M12,7.2 V12.2 L15.2,14", shownAt)) }
    val History by lazy {
        icon("History", lines("M4.5,13.4 a7.7,7.7 0 1 0 2,-6.6 L4.4,8.9 M4.4,4.6 V8.9 H8.7 M12,8.2 V12.4 L14.9,14", shownAt))
    }
    val Duration by lazy { icon("Duration", lines("${circle(12f, 13.4f, 7.2f)} M12,13.4 V9.8 M9.6,3.4 H14.4", shownAt)) }
    val MostPlayed by lazy { icon("MostPlayed", lines("M5.2,19.4 V12.6 M12,19.4 V4.6 M18.8,19.4 V9.2", shownAt)) }
    val Up by lazy { icon("Up", lines("M12,19.6 V4.8 M5.8,10.8 L12,4.6 18.2,10.8", shownAt)) }
    val Down by lazy { icon("Down", lines("M12,4.4 V19.2 M5.8,13.2 L12,19.4 18.2,13.2", shownAt)) }

    // ---- Settings ----
    val DataSaver by lazy {
        icon("DataSaver", lines("M5.6,18.6 a8.6,8.6 0 1 1 12.8,0 M12,13.4 L15.8,9.2", shownAt), solid(circle(12f, 13.4f, 1.9f)))
    }
    val Offline by lazy {
        icon("Offline", lines("M9.4,6 A5.7,5.7 0 0 1 17.6,9.8 a4.1,4.1 0 0 1 2.2,6.8 M6.6,9.6 a4.2,4.2 0 0 0 .4,8.4 H16 " +
            "M4.4,4.2 L19.6,19.8", shownAt))
    }
    val YouTube by lazy { icon("YouTube", lines("${circle(12f, 12f, 8.5f)}", shownAt), solid("M10.4,9 L15,12 L10.4,15 Z", 1.4f)) }
    val Telegram by lazy { icon("Telegram", lines("M20.2,4.4 L3.9,10.5 L10.4,13.6 L13.5,20.1 Z M10.4,13.6 L14.4,9.6", shownAt), mirrored = true) }
    val Moon by lazy { icon("Moon", solid("M19.6,14.8 A8,8 0 1 1 9.2,4.4 a6.4,6.4 0 0 0 10.4,10.4 Z", 1.9f)) }
    val Home by lazy {
        icon("Home", lines("M4,10.2 L12,3.9 L20,10.2 V18.4 A2.1,2.1 0 0 1 17.9,20.5 H14.6 V15.6 A2.6,2.6 0 0 0 9.4,15.6 " +
            "V20.5 H6.1 A2.1,2.1 0 0 1 4,18.4 Z", shownAt))
    }
    val Lyrics by lazy {
        icon("Lyrics", lines("M6,4.2 H18 a3,3 0 0 1 3,3 V14.8 a3,3 0 0 1 -3,3 H12.6 L8.2,20.8 V17.8 H6 a3,3 0 0 1 -3,-3 " +
            "V7.2 a3,3 0 0 1 3,-3 Z M8,9.1 H16 M8,13 H12.6", shownAt))
    }
    val Quality by lazy { icon("Quality", lines("M4.6,10 V14 M9.5,5.4 V18.6 M14.5,8.2 V15.8 M19.4,10.6 V13.4", shownAt)) }
    val Addons by lazy {
        icon("Addons", lines("M4,8.4 a1.8,1.8 0 0 1 1.8,-1.8 H8.4 a2.4,2.4 0 1 1 4.4,0 H15.4 a1.8,1.8 0 0 1 1.8,1.8 V11 " +
            "a2.4,2.4 0 1 1 0,4.4 V18.4 a1.8,1.8 0 0 1 -1.8,1.8 H5.8 a1.8,1.8 0 0 1 -1.8,-1.8 Z", shownAt))
    }
    val Library by lazy {
        icon("Library", lines("M4.3,7 V19.2 M8.2,5 V19.2 M15.4,17 V5.3 L20.4,4.1 V7.3", shownAt),
            solid(circle(13f, 17f, 2.6f)))
    }
    val Sync by lazy {
        icon("Sync", lines("M19.6,10.4 A7.9,7.9 0 0 0 5.4,7.6 L4.2,9.2 M4.2,4.8 V9.2 H8.6 M4.4,13.6 A7.9,7.9 0 0 0 " +
            "18.6,16.4 L19.8,14.8 M19.8,19.2 V14.8 H15.4", shownAt))
    }
    val Backup by lazy {
        icon("Backup", lines("M7.6,18 H7 a4.2,4.2 0 0 1 -.4,-8.4 A5.7,5.7 0 0 1 17.6,9.8 a4.1,4.1 0 0 1 -.4,8.2 H16.4 " +
            "M12,20.2 V12.4 M8.9,15.2 L12,12.1 15.1,15.2", shownAt))
    }
    val Storage by lazy {
        icon("Storage", lines("M10,3.8 H16.4 a2.2,2.2 0 0 1 2.2,2.2 V18 a2.2,2.2 0 0 1 -2.2,2.2 H7.6 a2.2,2.2 0 0 1 " +
            "-2.2,-2.2 V8.4 Z M10.4,8 V10 M14.2,8 V10", shownAt))
    }
    val Connection by lazy {
        icon("Connection", lines("${rect(3.8f, 4f, 16.4f, 6.6f, 2f)} ${rect(3.8f, 13.4f, 16.4f, 6.6f, 2f)}", shownAt),
            solid(circle(8f, 7.3f, 1.2f)),
            solid(circle(8f, 16.7f, 1.2f)))
    }
    val About by lazy { icon("About", lines("${circle(12f, 12f, 8.5f)} M12,11.6 V15.8", shownAt), solid(circle(12f, 8f, 1.35f))) }
    val Video by lazy {
        icon("Video", lines("${rect(3.4f, 4.8f, 17.2f, 14.4f, 3.2f)}", shownAt),
            solid("M10.4,9 L15,12 L10.4,15 Z", 1.4f))
    }
    val Translate by lazy {
        icon("Translate", lines("M3.8,5.6 H12.2 M8,3.8 V5.6 M10.6,5.6 C9.9,8.6 7.9,11 4.8,12.5 M6.4,8.4 C7.4,10 8.9,11.2 " +
            "10.7,12 M12.6,20.2 L16.3,11.4 20,20.2 M14,16.9 H18.6", shownAt))
    }
    val Drop by lazy {
        icon("Drop", lines("M12,3.6 C15.8,7.6 18,10.8 18,14.2 a6,6 0 0 1 -12,0 C6,10.8 8.2,7.6 12,3.6 Z", shownAt))
    }
    val Motion by lazy { icon("Motion", lines("${circle(14.8f, 12f, 5.4f)} M8.4,6.6 H4.6 M6.2,12 H3.4 M8.4,17.4 H4.6", shownAt)) }
    val Broom by lazy {
        icon("Broom", lines("M19.4,4.2 L13.4,10.4 M10.2,8.2 a3.4,3.4 0 0 1 4.8,0 l.6,.6 a3.4,3.4 0 0 1 0,4.8 M10.2,8.2 " +
            "C8,10 6,10.6 3.8,10.8 C5.6,16.2 8.4,18.8 13,20 C13.4,17.6 14,15.6 15.6,13.6", shownAt))
    }
    val Key by lazy { icon("Key", lines("${circle(7.9f, 15.6f, 4.2f)} M11,12.5 L19.6,3.9 M15.6,7.9 L18.9,11.2", shownAt)) }
    val Update by lazy {
        icon("Update", lines("${rect(5.8f, 3.2f, 12.4f, 17.6f, 3f)} M12,7.4 V14.2 M9,11.6 L12,14.6 15,11.6", shownAt))
    }
    val Code by lazy { icon("Code", lines("M8.2,6.8 L3.2,12 8.2,17.2 M15.8,6.8 L20.8,12 15.8,17.2", shownAt)) }
    val People by lazy {
        icon("People", lines("${circle(9f, 8.2f, 3.5f)} M2.8,19 a6.2,5.8 0 0 1 12.4,0 M15.6,4.9 a3.5,3.5 0 0 1 0,6.6 " +
            "M18,13.8 a6.2,5.8 0 0 1 3.4,5.2", shownAt))
    }
    val Note by lazy {
        icon("Note", lines("M10.6,17 V6.4 L18.8,4.6 V15.2", shownAt),
            solid(circle(8f, 17f, 2.6f)),
            solid(circle(16.2f, 15.2f, 2.6f)))
    }
    val Sliders by lazy {
        icon("Sliders", lines("M3.8,7.6 H11.2 M17,7.6 H20.2 M3.8,16.4 H7 M12.8,16.4 H20.2 ${circle(14.1f, 7.6f, 2.5f)} " +
            "${circle(9.9f, 16.4f, 2.5f)}", shownAt))
    }
    val Crossfade by lazy { icon("Crossfade", lines("M3.4,7 C11,7 13,17 20.6,17 M3.4,17 C11,17 13,7 20.6,7", shownAt)) }
    val Phone by lazy { icon("Phone", lines("${rect(6f, 3.2f, 12f, 17.6f, 3f)} M10.8,17 H13.2", shownAt)) }
    val Bolt by lazy { icon("Bolt", lines("M13.4,3.6 L5.6,13.4 H11.2 L10.6,20.4 L18.4,10.6 H12.8 Z", shownAt)) }
    val Chip by lazy {
        icon("Chip", lines("${rect(6.4f, 6.4f, 11.2f, 11.2f, 2.4f)} M9.6,3.4 V6.2 M14.4,3.4 V6.2 M9.6,17.8 V20.6 " +
            "M14.4,17.8 V20.6 M3.4,9.6 H6.2 M3.4,14.4 H6.2 M17.8,9.6 H20.6 M17.8,14.4 H20.6", shownAt))
    }
    val Waves by lazy {
        icon("Waves", lines("M3.2,9.4 C5.6,6.6 8.4,6.6 12,9.4 S18.4,12.2 20.8,9.4 M3.2,15.8 C5.6,13 8.4,13 12,15.8 " +
            "S18.4,18.6 20.8,15.8", shownAt))
    }
    val Paste by lazy {
        icon("Paste", lines("M8.6,5.4 H7.4 a2.2,2.2 0 0 0 -2.2,2.2 V18.2 a2.2,2.2 0 0 0 2.2,2.2 H16.6 a2.2,2.2 0 0 0 " +
            "2.2,-2.2 V7.6 a2.2,2.2 0 0 0 -2.2,-2.2 H15.4 ${rect(8.8f, 3.4f, 6.4f, 4f, 1.6f)}", shownAt))
    }
    val Chevron by lazy { icon("Chevron", lines("M10,7.2 L14.8,12 L10,16.8", shownAt), mirrored = true) }

    // ---- Pages ----
    val Search by lazy { icon("Search", lines("${circle(10.6f, 10.6f, 6.4f)} M15.4,15.4 L20.2,20.2", shownAt)) }
    val Add by lazy { icon("Add", lines("M12,5 V19 M5,12 H19", shownAt)) }
    val More by lazy {
        icon("More", solid(circle(5f, 12f, 1.55f)),
            solid(circle(12f, 12f, 1.55f)),
            solid(circle(19f, 12f, 1.55f)))
    }
    val Pause by lazy { icon("Pause", solid(rect(5.8f, 4.6f, 4.4f, 14.8f, 1.5f)), solid(rect(13.8f, 4.6f, 4.4f, 14.8f, 1.5f))) }
    val Grid by lazy {
        icon("Grid", lines("${rect(4f, 4f, 6.6f, 6.6f, 1.6f)} ${rect(13.4f, 4f, 6.6f, 6.6f, 1.6f)} " +
            "${rect(4f, 13.4f, 6.6f, 6.6f, 1.6f)} ${rect(13.4f, 13.4f, 6.6f, 6.6f, 1.6f)}", shownAt))
    }
    val Back by lazy { icon("Back", lines("M14.8,5 L7.8,12 L14.8,19", shownAt), mirrored = true) }
    val Forward by lazy { icon("Forward", lines("M4.8,12 H19 M13,5.8 L19.2,12 L13,18.2", shownAt), mirrored = true) }
    val Undo by lazy { icon("Undo", lines("M8.6,5.2 L4.4,9.4 L8.6,13.6 M4.4,9.4 H14.6 a5,5 0 0 1 0,10 H9.4", shownAt)) }
    val Camera by lazy {
        icon("Camera", lines("M7.4,7 L8.9,4.8 H15.1 L16.6,7 H18 a2.6,2.6 0 0 1 2.6,2.6 V16.8 a2.6,2.6 0 0 1 -2.6,2.6 H6 " +
            "a2.6,2.6 0 0 1 -2.6,-2.6 V9.6 A2.6,2.6 0 0 1 6,7 Z ${circle(12f, 13f, 3.3f)}", shownAt))
    }
    val Headphones by lazy {
        icon("Headphones", lines("M3.8,15.6 V12 a8.2,8.2 0 0 1 16.4,0 V15.6", shownAt),
            solid(rect(3f, 13.4f, 4.6f, 7f, 2f)),
            solid(rect(16.4f, 13.4f, 4.6f, 7f, 2f)))
    }
    val Lock by lazy { icon("Lock", lines("${rect(5f, 10.4f, 14f, 10f, 2.8f)} M8,10.2 V7.8 a4,4 0 0 1 8,0 V10.2", shownAt)) }
    val Globe by lazy {
        icon("Globe", lines("${circle(12f, 12f, 8.6f)} M3.6,12 H20.4 M12,3.4 C8.4,7 8.4,17 12,20.6 C15.6,17 15.6,7 12,3.4 " +
            "Z", shownAt))
    }
    val Bot by lazy {
        icon("Bot", lines("${rect(4.4f, 8.4f, 15.2f, 11.2f, 3.2f)} M12,8.2 V5", shownAt),
            solid(circle(12f, 4.4f, 1.5f)),
            solid(circle(9.2f, 14f, 1.4f)),
            solid(circle(14.8f, 14f, 1.4f)))
    }
    val Drag by lazy { icon("Drag", lines("M5,9.4 H19 M5,14.6 H19", shownAt)) }
    val HeartFilled by lazy {
        icon("HeartFilled", solid("M12,19.6 C6,15.6 3.8,12.4 3.8,9.2 A4.5,4.5 0 0 1 12,6.8 A4.5,4.5 0 0 1 20.2,9.2 C20.2,12.4 18,15.6 12,19.6 Z", 1f))
    }
    val Account by lazy {
        icon("Account", lines("${circle(12f, 12f, 8.6f)} ${circle(12f, 9.8f, 2.9f)} M6.4,18.2 a6.6,6.6 0 0 1 11.2,0", shownAt))
    }
    val Clear by lazy { icon("Clear", lines("${circle(12f, 12f, 8.6f)} M9.2,9.2 L14.8,14.8 M14.8,9.2 L9.2,14.8", shownAt)) }
    val Kept by lazy { icon("Kept", lines("${circle(12f, 12f, 8.6f)} M12,7.6 V15.8 M8.6,12.6 L12,16 L15.4,12.6", shownAt)) }

    // ---- Welcome ----
    val Sparkle by lazy {
        icon("Sparkle", lines("M10,5.4 C10.7,9.6 12.4,11.3 16.6,12 C12.4,12.7 10.7,14.4 10,18.6 C9.3,14.4 7.6,12.7 3.4,12 " +
            "C7.6,11.3 9.3,9.6 10,5.4 Z M18.4,3.6 V7.6 M16.4,5.6 H20.4 M18.8,16.8 V19.8 M17.3,18.3 H20.3", shownAt))
    }
    val Car by lazy {
        icon("Car", lines("M4.2,11.6 L6,6.8 a2.4,2.4 0 0 1 2.2,-1.6 H15.8 a2.4,2.4 0 0 1 2.2,1.6 L19.8,11.6 " +
            "${rect(3.6f, 11.4f, 16.8f, 6.2f, 2.2f)} M6.4,17.8 V19.8 M17.6,17.8 V19.8", shownAt),
            solid(circle(7.4f, 14.5f, 1.2f)), solid(circle(16.6f, 14.5f, 1.2f)))
    }
    val Widgets by lazy {
        icon("Widgets", lines("${rect(3.8f, 3.8f, 16.4f, 7.2f, 2.2f)} ${rect(3.8f, 14f, 6.4f, 6.2f, 1.8f)} " +
            "${rect(13.8f, 14f, 6.4f, 6.2f, 1.8f)}", shownAt))
    }
}
