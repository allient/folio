package com.allient.folio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Name prefix that tells [LucideGlyph] a vector is one of Folio's own: it keeps [FOLIO_OWN_STROKE] and its filled dot. */
internal const val FOLIO_ICON_PREFIX = "folio-"
/** Stroke of Folio's own icons on the 24-unit grid. */
internal const val FOLIO_OWN_STROKE = 1.75f

/**
 * Folio's icon pack (`packages/brand/icons`, the source: change an icon there and here together). One rounded line, and one filled
 * dot, the dot of the F in the logo, where the pen touches down. Plain signs have no dot. Draw them with [LucideGlyph].
 */
object FolioIcons {
    val Library: ImageVector by lazy { icon("library", "M5 4.5v15M9.5 4.5v15M13.6 5.3l3.7 14.2", 20.6f, 18.8f, 1.6f) }
    val Notebook: ImageVector by lazy { icon("notebook", "M18.5 13.5V5A1.5 1.5 0 0 0 17 3.5H8A1.5 1.5 0 0 0 6.5 5v14A1.5 1.5 0 0 0 8 20.5h9M4.5 8h4M4.5 12h4M4.5 16h4", 18.7f, 17.3f, 1.6f) }
    val Canvas: ImageVector by lazy { icon("canvas", "M12 12c-2-2.9-3.4-4-5-4a4 4 0 0 0 0 8c1.6 0 3-1.1 5-4c2-2.9 3.4-4 5-4a4 4 0 0 1 3.9 4.8", 18.4f, 16.1f, 1.6f) }
    val Book: ImageVector by lazy { icon("book", "M20.5 11.5V18c-4 0-6.5.5-8.5 2c-2-1.5-4.5-2-8.5-2V4.5c4 0 6.5.5 8.5 2c1.6-1.2 3.5-1.8 6-2M12 6.5V20", 20.4f, 7.7f, 1.6f) }
    val Board: ImageVector by lazy { icon("board", "M20.5 9.5V6A1.5 1.5 0 0 0 19 4.5H5A1.5 1.5 0 0 0 3.5 6v9A1.5 1.5 0 0 0 5 16.5h14M12 16.5v4M8 20.5h8M7.5 12.5l3-4l2.5 2.5l2.5-3", 20.5f, 13.3f, 1.6f) }
    val Folder: ImageVector by lazy { icon("folder", "M20.5 11.5V8.5A1.5 1.5 0 0 0 19 7h-7L9.8 4.5H5A1.5 1.5 0 0 0 3.5 6v12A1.5 1.5 0 0 0 5 19.5h14a1.5 1.5 0 0 0 1.5-1.5", 20.5f, 14.8f, 1.6f) }
    val FolderNew: ImageVector by lazy { icon("folder-new", "M20.5 11.5V8.5A1.5 1.5 0 0 0 19 7h-7L9.8 4.5H5A1.5 1.5 0 0 0 3.5 6v12A1.5 1.5 0 0 0 5 19.5h14a1.5 1.5 0 0 0 1.5-1.5M12 10.5v5.5M9.25 13.25h5.5", 20.5f, 14.8f, 1.6f) }
    val Recent: ImageVector by lazy { icon("recent", "M20.5 12a8.5 8.5 0 1 1-4.6-7.55M12 7.5V12l3 2", 19.3f, 7.4f, 1.6f) }
    val Chat: ImageVector by lazy { icon("chat", "M20.5 11.7a8.3 7.7 0 0 1-8.5 7.6 9.4 9.4 0 0 1-3.7-.8L4 19.8l1.3-3.9A7.2 7.2 0 0 1 3.5 11.7 8.3 7.7 0 0 1 12 4a8.3 7.7 0 0 1 8.5 7.7Z", 12f, 11.7f, 1.5f) }
    val Favorite: ImageVector by lazy { icon("favorite", "M12 3.5l2.6 5.4l5.9.8l-4.3 4.1l1 5.9L12 16.9l-5.2 2.8l1-5.9L3.5 9.7l5.9-.8z", 12f, 12.3f, 1.6f) }
    val Trash: ImageVector by lazy { icon("trash", "M4.5 7h15M9.5 7V4.5h5V7M6.5 7l.8 12a1.5 1.5 0 0 0 1.5 1.5h6.4a1.5 1.5 0 0 0 1.5-1.5l.25-4", 17.3f, 11.2f, 1.6f) }
    val Search: ImageVector by lazy { icon("search", "M17 10.5a6.5 6.5 0 1 1-13 0a6.5 6.5 0 1 1 13 0M15.2 15.2l2.6 2.6", 20.4f, 20.4f, 1.6f) }
    val Settings: ImageVector by lazy { icon("settings", "M4 7h8.5M18 7h2M4 17h1.5M11.5 17H20M18 7a2.7 2.7 0 1 1-5.4 0a2.7 2.7 0 1 1 5.4 0", 8.5f, 17f, 2.5f) }
    val Sidebar: ImageVector by lazy { icon("sidebar", "M5 4.5h14A1.5 1.5 0 0 1 20.5 6v12a1.5 1.5 0 0 1-1.5 1.5H5A1.5 1.5 0 0 1 3.5 18V6A1.5 1.5 0 0 1 5 4.5M9.5 4.5v15", 6.5f, 8.3f, 1.3f) }
    val Backup: ImageVector by lazy { icon("backup", "M12 3.5l7.5 2.5v5.5c0 4.5-3 7.5-7.5 9c-4.5-1.5-7.5-4.5-7.5-9V6zM8.8 12.2l2.3 2.3l2.5-3", 15.2f, 9.2f, 1.5f) }
    val Tag: ImageVector by lazy { icon("tag", "M12.5 3.5h7.5a.5.5 0 0 1 .5.5v7.5l-8.7 8.7a1.5 1.5 0 0 1-2.1 0l-5.9-5.9a1.5 1.5 0 0 1 0-2.1z", 16.3f, 7.7f, 1.6f) }
    val Sort: ImageVector by lazy { icon("sort", "M8 19V5M4.5 8.5L8 5l3.5 3.5M16.5 9v10M13 15.5l3.5 3.5l3.5-3.5", 16.5f, 5f, 1.6f) }
    val Grid: ImageVector by lazy { icon("grid", "M4.5 4.5h6v6h-6zM13.5 4.5h6v6h-6zM4.5 13.5h6v6h-6z", 16.5f, 16.5f, 2.6f) }
    val List: ImageVector by lazy { icon("list", "M9 6h11M9 12h11M9 18h11M4.6 12h.3M4.6 18h.3", 4.75f, 6f, 1.7f) }
    val Info: ImageVector by lazy { icon("info", "M20.5 12a8.5 8.5 0 1 1-17 0a8.5 8.5 0 1 1 17 0M12 11.5v5", 12f, 7.9f, 1.4f) }
    val Language: ImageVector by lazy { icon("language", "M20.5 12a8.5 8.5 0 1 1-17 0a8.5 8.5 0 1 1 17 0M3.5 12h17M12 3.5c-4.8 5-4.8 12 0 17c4.8-5 4.8-12 0-17") }
    val Pen: ImageVector by lazy { icon("pen", "M12 20.5l-5-8l3.2-9h3.6l3.2 9zM12 20.5v-6", 12f, 11.6f, 1.8f) }
    val Pencil: ImageVector by lazy { icon("pencil", "M6 14.7L16.3 4.5L19.8 8L9.5 18.3L8 18.6M6 14.7l-.4 1.7M13.8 7l3.5 3.5", 5f, 19.3f, 1.6f) }
    val Highlighter: ImageVector by lazy { icon("highlighter", "M8.5 13.5L16 4.5l4.5 4L13 17l-4.5.5L7 16zM7 16l-3 4h4.3l1.4-2.6M13 20.5h3.5", 19.8f, 20.5f, 1.6f) }
    val Brush: ImageVector by lazy { icon("brush", "M20 4c-5 2.5-8.5 6-10.5 9.5l2.5 2.2C15 13 18 9 20 4M9.5 13.5c-2.5 0-3.5 1.5-3.8 3.5c-.2 1.5-.9 2.5-2.2 3c3.5 1 8 .2 8.5-4.3M14 20.5h2.5", 19.8f, 20.5f, 1.6f) }
    val Eraser: ImageVector by lazy { icon("eraser", "M13.5 4.5L20 11l-9 9H8l-4.5-4.5zM8.5 9.5L15 16M14.5 20h2", 19.8f, 20f, 1.6f) }
    val Lasso: ImageVector by lazy { icon("lasso", "M5.5 15.7C3.9 14.5 3 12.9 3 11.2C3 7.2 7 4 12 4s9 3.2 9 7.2s-4 7.2-9 7.2", 8.2f, 18f, 1.6f) }
    val Shapes: ImageVector by lazy { icon("shapes", "M12 3.5l4.5 7.5h-9zM4 14h6.5v6.5H4z", 17f, 17.25f, 3.4f) }
    val Text: ImageVector by lazy { icon("text", "M5 7V4.5h14V7M12 4.5v15M9 19.5h6", 19.3f, 19.5f, 1.4f) }
    val Fill: ImageVector by lazy { icon("fill", "M11 4.5l7.5 7.5l-6.8 6.8a1.5 1.5 0 0 1-2.1 0l-5.4-5.4a1.5 1.5 0 0 1 0-2.1zM4 12.5h14M8.5 2.5L12 6", 20.3f, 18.6f, 1.9f) }
    val Ruler: ImageVector by lazy { icon("ruler", "M15.5 3.5l5 5l-12 12l-5-5zM12.5 6.5l2 2M9.5 9.5l2.5 2.5M6.5 12.5l2 2") }
    val Laser: ImageVector by lazy { icon("laser", "M4 20l8.5-8.5M17.5 1.8v1.4M22.2 6.5h-1.4M20.8 3.2l-1 1M20.8 9.8l-1-1M14.2 3.2l1 1", 17.3f, 6.7f, 1.9f) }
    val Beautify: ImageVector by lazy { icon("beautify", "M3 14.5c1.2-5 2.5-7.5 3.5-7c1.2.6-.8 6.5.6 7c1.2.4 1.9-3.5 3.2-3.5M14.5 18L18 7.5L21.5 18M15.7 14.5h4.6", 12f, 13.4f, 1.4f) }
    val Stamp: ImageVector by lazy { icon("stamp", "M9.5 10.5C9.5 9 8.5 8 8.5 6.5a3.5 3.5 0 0 1 7 0c0 1.5-1 2.5-1 4v2h3a2 2 0 0 1 2 2V17h-15v-2.5a2 2 0 0 1 2-2h3zM5 20.5h10", 18.6f, 20.5f, 1.6f) }
    val Sticker: ImageVector by lazy { icon("sticker", "M20.5 12A8.5 8.5 0 1 0 12 20.5zM12 20.5c0-5 3.5-8.5 8.5-8.5M14 8.5v1.5M7.5 13.5c.8 1 1.7 1.5 2.8 1.5", 9f, 9.3f, 1.4f) }
    val Sticky: ImageVector by lazy { icon("sticky", "M20 13V5.5A1.5 1.5 0 0 0 18.5 4h-13A1.5 1.5 0 0 0 4 5.5v13A1.5 1.5 0 0 0 5.5 20H13zM13 20v-5.5a1.5 1.5 0 0 1 1.5-1.5H20", 8.7f, 8.7f, 1.6f) }
    val Table: ImageVector by lazy { icon("table", "M5 4.5h14A1.5 1.5 0 0 1 20.5 6v12a1.5 1.5 0 0 1-1.5 1.5H5A1.5 1.5 0 0 1 3.5 18V6A1.5 1.5 0 0 1 5 4.5M3.5 9.5h17M3.5 14.5h17M10 9.5v10", 6.8f, 7f, 1.2f) }
    val Image: ImageVector by lazy { icon("image", "M5 4.5h14A1.5 1.5 0 0 1 20.5 6v12a1.5 1.5 0 0 1-1.5 1.5H5A1.5 1.5 0 0 1 3.5 18V6A1.5 1.5 0 0 1 5 4.5M4 17l4.5-5l4 4.5l2.5-2.5l5 4.5", 15.5f, 9f, 1.6f) }
    val Camera: ImageVector by lazy { icon("camera", "M8 6.5L9.5 4h5L16 6.5h3A1.5 1.5 0 0 1 20.5 8v10a1.5 1.5 0 0 1-1.5 1.5H5A1.5 1.5 0 0 1 3.5 18V8A1.5 1.5 0 0 1 5 6.5zM15.9 13a3.9 3.9 0 1 1-7.8 0a3.9 3.9 0 1 1 7.8 0", 12f, 13f, 1.4f) }
    val Code: ImageVector by lazy { icon("code", "M8 7l-5 5l5 5M16 7l5 5l-5 5M13.5 5l-2.2 10", 10.6f, 18.8f, 1.6f) }
    val Connector: ImageVector by lazy { icon("connector", "M3.5 4h6v6h-6zM14.5 14.5h6v6h-6zM9.5 7H16a1.5 1.5 0 0 1 1.5 1.5", 17.5f, 11.7f, 1.6f) }
    val Pressure: ImageVector by lazy { icon("pressure", "M4 4v14.5A1.5 1.5 0 0 0 5.5 20H20M7.5 16.5c5.5 0 7-4 8.3-7.5", 17.2f, 5.6f, 1.6f) }
    val Gestures: ImageVector by lazy { icon("gestures", "M8.5 20.5c-2-1.5-3.5-4-4.5-6.5c-.6-1.5 1.2-2.5 2.2-1.2L8 15V7.5a1.5 1.5 0 0 1 3 0V12c0-1.5 3-1.3 3 .3c0-1.3 2.8-1.1 2.8.4c0-1 2.2-.8 2.2.7V16c0 2-.8 3.5-1.5 4.5", 9.5f, 3.3f, 1.5f) }
    val Layers: ImageVector by lazy { icon("layers", "M12 3.5l9 4.5l-9 4.5L3 8zM3.5 12.5l8.5 4.3l8.5-4.3M3.5 16.8L12 21l4.5-2.2", 19.8f, 17.1f, 1.6f) }
    val Template: ImageVector by lazy { icon("template", "M5.5 3.5h13A1.5 1.5 0 0 1 20 5v14a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 19V5a1.5 1.5 0 0 1 1.5-1.5M4 8.5h16M9 8.5v12M12.5 12.5h4M12.5 16h4", 6.6f, 6f, 1.1f) }
    val Bookmark: ImageVector by lazy { icon("bookmark", "M6.5 3.5h11v17L12 16.5l-5.5 4z", 12f, 9.3f, 1.6f) }
    val Highlight: ImageVector by lazy { icon("highlight", "M5 4.5h14A1.5 1.5 0 0 1 20.5 6v12a1.5 1.5 0 0 1-1.5 1.5H5A1.5 1.5 0 0 1 3.5 18V6A1.5 1.5 0 0 1 5 4.5M8.5 16l3.5-8.5l3.5 8.5M9.7 13.2h4.6") }
    val Underline: ImageVector by lazy { icon("underline", "M8 4v7a4 4 0 0 0 8 0V4M5 20h11", 19.6f, 20f, 1.6f) }
    val Note: ImageVector by lazy { icon("note", "M20 4.5H4v12h4V20l4-3.5h8z", 12f, 10.5f, 1.6f) }
    val Contents: ImageVector by lazy { icon("contents", "M5 8.5V18h4M5 12.5h4M12 12.5h8M12 18h6M9 6h11", 5f, 6f, 1.7f) }
    val Split: ImageVector by lazy { icon("split", "M5 4.5h14A1.5 1.5 0 0 1 20.5 6v12a1.5 1.5 0 0 1-1.5 1.5H5A1.5 1.5 0 0 1 3.5 18V6A1.5 1.5 0 0 1 5 4.5M12 4.5v15", 16.3f, 12f, 1.6f) }
    val Contrast: ImageVector by lazy { icon("contrast", "M20.5 12a8.5 8.5 0 1 1-17 0a8.5 8.5 0 1 1 17 0M12 3.5v17M12 8h7M12 12h8.5M12 16h7") }
    val Light: ImageVector by lazy { icon("light", "M12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M5.3 18.7l1.4-1.4M17.3 6.7l1.4-1.4", 12f, 12f, 3.8f) }
    val Night: ImageVector by lazy { icon("night", "M20 14A8.5 8.5 0 1 1 10 4a7 7 0 0 0 10 10", 17.3f, 6.3f, 1.6f) }
    val Scan: ImageVector by lazy { icon("scan", "M4 8.5V5.5A1.5 1.5 0 0 1 5.5 4H8.5M15.5 4h3A1.5 1.5 0 0 1 20 5.5v3M20 15.5v3a1.5 1.5 0 0 1-1.5 1.5h-3M8.5 20h-3A1.5 1.5 0 0 1 4 18.5v-3M8 9.5h8M8 13h8", 9f, 16.5f, 1.3f) }
    val Flashcards: ImageVector by lazy { icon("flashcards", "M4.5 9.5H17A1.5 1.5 0 0 1 18.5 11v7.5A1.5 1.5 0 0 1 17 20H4.5A1.5 1.5 0 0 1 3 18.5V11A1.5 1.5 0 0 1 4.5 9.5M6 6.5h13.5A1.5 1.5 0 0 1 21 8v8M9 3.5h9", 10.75f, 14.75f, 1.9f) }
    val Timer: ImageVector by lazy { icon("timer", "M19.5 13a7.5 7.5 0 1 1-15 0a7.5 7.5 0 1 1 15 0M9.5 2.5h5M12 13V9", 12f, 13.3f, 1.6f) }
    val Record: ImageVector by lazy { icon("record", "M12 3.5a3 3 0 0 1 3 3V11a3 3 0 0 1-6 0V6.5a3 3 0 0 1 3-3M5.5 11a6.5 6.5 0 0 0 13 0", 12f, 20.6f, 1.6f) }
    val Pages: ImageVector by lazy { icon("pages", "M9 3.5h5.5L19 8v7.5A1.5 1.5 0 0 1 17.5 17H9a1.5 1.5 0 0 1-1.5-1.5V5A1.5 1.5 0 0 1 9 3.5M14.5 3.5V8H19M4.5 7.5V19A1.5 1.5 0 0 0 6 20.5h6.5", 15.9f, 20.5f, 1.6f) }
    val Globe: ImageVector by lazy { icon("globe", "M20.5 12a8.5 8.5 0 1 1-17 0a8.5 8.5 0 1 1 17 0M3.5 12h17M12 3.5c-5 4.8-5 12.2 0 17M12 3.5c5 4.8 5 12.2 0 17") }
    val File: ImageVector by lazy { icon("file", "M14 3.5H6.5A1.5 1.5 0 0 0 5 5v14a1.5 1.5 0 0 0 1.5 1.5h11A1.5 1.5 0 0 0 19 19V8.5zM14 3.5V8.5H19M8.5 13h7M8.5 16.5h4") }
    val PageAdd: ImageVector by lazy { icon("page-add", "M14 3.5H6.5A1.5 1.5 0 0 0 5 5v14a1.5 1.5 0 0 0 1.5 1.5h11A1.5 1.5 0 0 0 19 19V8.5zM14 3.5V8.5H19M12 11.5v5.5M9.25 14.25h5.5") }
    val Back: ImageVector by lazy { icon("back", "M16 12H5M11 5.5L4.5 12l6.5 6.5", 20f, 12f, 1.6f) }
    val Undo: ImageVector by lazy { icon("undo", "M8.5 5L4 9.5L8.5 14M4 9.5h9.5a5.3 5.3 0 0 1 4.9 7", 16f, 19f, 1.6f) }
    val Redo: ImageVector by lazy { icon("redo", "M15.5 5L20 9.5L15.5 14M20 9.5h-9.5a5.3 5.3 0 0 0-4.9 7", 8f, 19f, 1.6f) }
    val Repeat: ImageVector by lazy { icon("repeat", "M4.5 11.5V10a3 3 0 0 1 3-3H19M16 4l3 3l-3 3M19.5 12.5V14a3 3 0 0 1-3 3H5M8 14l-3 3l3 3") }
    val Bell: ImageVector by lazy { icon("bell", "M6.5 16.5V11a5.5 5.5 0 0 1 11 0v5.5M4.5 16.5h15M12 5.5V3.5", 12f, 19.9f, 1.7f) }
    val Sync: ImageVector by lazy { icon("sync", "M19.5 10a8 8 0 0 0-14.4-2.2M4.5 14a8 8 0 0 0 14.4 2.2M5 4v4h4", 18.8f, 19.6f, 1.6f) }
    val Listen: ImageVector by lazy { icon("listen", "M4 9.8v4.4h3.4l4.6 3.8V6L7.4 9.8zM17.6 7.2a7 7 0 0 1 0 9.6", 15.6f, 12f, 1.5f) }
    val Transcript: ImageVector by lazy { icon("transcript", "M4 9v6M7.5 6v12M11 9v6M14.5 8H20M14.5 12H20", 15.2f, 16f, 1.6f) }
    val Plus: ImageVector by lazy { icon("plus", "M12 5v14M5 12h14") }
    val Close: ImageVector by lazy { icon("close", "M6 6l12 12M18 6L6 18") }
    val Check: ImageVector by lazy { icon("check", "M5 12.5l4.5 4.5L19 7") }
    val More: ImageVector by lazy { icon("more", "M5.4 12a.6.6 0 1 1-1.2 0a.6.6 0 1 1 1.2 0M19.8 12a.6.6 0 1 1-1.2 0a.6.6 0 1 1 1.2 0", 12f, 12f, 1.6f) }
    val Down: ImageVector by lazy { icon("down", "M6 9.5l6 6l6-6") }
    val Left: ImageVector by lazy { icon("left", "M14.5 6l-6 6l6 6") }
    val Calendar: ImageVector by lazy { icon("calendar", "M5.5 5.5h13A1.5 1.5 0 0 1 20 7v11.5a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18.5V7a1.5 1.5 0 0 1 1.5-1.5M4 10h16M8.5 3.5v4M15.5 3.5v4", 15.8f, 15.2f, 1.7f) }
    val Right: ImageVector by lazy { icon("right", "M9.5 6l6 6l-6 6") }
    val Share: ImageVector by lazy { icon("share", "M12 14.5V4M8 7.5l4-4l4 4M5 13V19a1.5 1.5 0 0 0 1.5 1.5h11A1.5 1.5 0 0 0 19 19v-1", 19f, 14.3f, 1.6f) }
    val Import: ImageVector by lazy { icon("import", "M12 3.5v11M8 10.5l4 4l4-4M5 13V19a1.5 1.5 0 0 0 1.5 1.5h11A1.5 1.5 0 0 0 19 19v-1", 19f, 14.3f, 1.6f) }
    val Copy: ImageVector by lazy { icon("copy", "M10 8.5h8.5A1.5 1.5 0 0 1 20 10v9a1.5 1.5 0 0 1-1.5 1.5H10A1.5 1.5 0 0 1 8.5 19v-9A1.5 1.5 0 0 1 10 8.5M5 15.5A1.5 1.5 0 0 1 3.5 14V5A1.5 1.5 0 0 1 5 3.5h7.5", 15.9f, 4.3f, 1.6f) }
    val Cut: ImageVector by lazy { icon("cut", "M8.3 8.3L20 20M8.3 15.7L20 4M9 6.5a2.7 2.7 0 1 1-5.4 0a2.7 2.7 0 1 1 5.4 0M9 17.5a2.7 2.7 0 1 1-5.4 0a2.7 2.7 0 1 1 5.4 0", 12f, 12f, 1.7f) }
    val Paste: ImageVector by lazy { icon("paste", "M9 4.5H6.5A1.5 1.5 0 0 0 5 6v13a1.5 1.5 0 0 0 1.5 1.5h11A1.5 1.5 0 0 0 19 19V6a1.5 1.5 0 0 0-1.5-1.5H15M9 3h6v3.5H9zM9 11.5h6", 9.6f, 15.8f, 1.4f) }
    val Rename: ImageVector by lazy { icon("rename", "M15 4.5L19.5 9L9 19.5H4.5V15zM12.5 7l4.5 4.5M13.5 19.5h2.5", 19.6f, 19.5f, 1.6f) }
    val Lock: ImageVector by lazy { icon("lock", "M7 10.5V8a5 5 0 0 1 10 0v2.5M6.5 10.5h11A1.5 1.5 0 0 1 19 12v7a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 5 19v-7a1.5 1.5 0 0 1 1.5-1.5", 12f, 15.5f, 1.8f) }
    val Show: ImageVector by lazy { icon("show", "M3 12c2.5-4.3 5.5-6.5 9-6.5s6.5 2.2 9 6.5c-2.5 4.3-5.5 6.5-9 6.5S5.5 16.3 3 12", 12f, 12f, 2.6f) }
    val Hide: ImageVector by lazy { icon("hide", "M4 10c2 3.5 4.7 5.5 8 5.5s6-2 8-5.5M6.5 14.3l-1.8 2.5M12 15.5v3M17.5 14.3l1.8 2.5") }
    val ZoomIn: ImageVector by lazy { icon("zoom-in", "M17 10.5a6.5 6.5 0 1 1-13 0a6.5 6.5 0 1 1 13 0M15.2 15.2l2.6 2.6M10.5 7.7v5.6M7.7 10.5h5.6", 20.4f, 20.4f, 1.6f) }
    val ZoomOut: ImageVector by lazy { icon("zoom-out", "M17 10.5a6.5 6.5 0 1 1-13 0a6.5 6.5 0 1 1 13 0M15.2 15.2l2.6 2.6M7.7 10.5h5.6", 20.4f, 20.4f, 1.6f) }
    val Focus: ImageVector by lazy { icon("focus", "M4 9V5.5A1.5 1.5 0 0 1 5.5 4H9M15 4h3.5A1.5 1.5 0 0 1 20 5.5V9M20 15v3.5a1.5 1.5 0 0 1-1.5 1.5H15M9 20H5.5A1.5 1.5 0 0 1 4 18.5V15", 12f, 12f, 1.9f) }
    val Rotate: ImageVector by lazy { icon("rotate", "M19.5 12a7.5 7.5 0 1 1-2.3-5.4M19.5 3.5V8H15", 12f, 12f, 1.6f) }
    val Flip: ImageVector by lazy { icon("flip", "M12 3.5v17M9 7L3.5 17H9zM15 7l5.5 10H15z") }
    val Front: ImageVector by lazy { icon("front", "M10 10h10v10H10zM4 13.5V4h9.5", 15f, 15f, 1.9f) }
    val Behind: ImageVector by lazy { icon("behind", "M4 4h10v10H4zM17.5 10H20v10H10v-2.5", 9f, 9f, 1.9f) }
    val Palette: ImageVector by lazy { icon("palette", "M12 3.5a8.5 8.5 0 1 0 0 17c1.5 0 2-1 1.5-2c-.6-1.4.2-2.5 1.5-2.5h2a3.5 3.5 0 0 0 3.5-3.5c0-5-3.8-9-8.5-9M12 7.5h.3M15.9 9.7h.3", 8.3f, 10.4f, 1.5f) }
    val Dropper: ImageVector by lazy { icon("dropper", "M12 8l4 4M13.5 9.5L6 17v1.5h1.5L15 11M14 6.5l2-2a2.5 2.5 0 0 1 3.5 3.5l-2 2", 3.9f, 20.4f, 1.6f) }

    private fun icon(name: String, path: String, x: Float = 0f, y: Float = 0f, r: Float = 0f): ImageVector {
        val builder = ImageVector.Builder(FOLIO_ICON_PREFIX + name, 24.dp, 24.dp, 24f, 24f)
        builder.addPath(PathParser().parsePathString(path).toNodes(), stroke = SolidColor(Color.Black), strokeLineWidth = FOLIO_OWN_STROKE,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        if (r > 0f) builder.addPath(PathParser().parsePathString("M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z").toNodes(), fill = SolidColor(Color.Black))
        return builder.build()
    }
}
