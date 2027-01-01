package com.allient.folio

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import com.composables.icons.lucide.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

// Getters, not values: they follow the theme (FolioColors) every time they are read.
internal val ChromeInk: Color get() = FolioColors.Ink
internal val ChromeMuted: Color get() = FolioColors.ChromeMuted
internal val ChromeLine: Color get() = FolioColors.ChromeLine

internal enum class InkIcon(val path: String) {
    TodoPaper("M3 5 H8 V10 H3 Z M12 7.5 H21 M3 16.5 L5 18.5 L8.5 14.5 M12 17 H21"),
    ReaderTabList("M3 6 H5 M8 6 H21 M3 12 H5 M8 12 H21 M3 18 H5 M8 18 H21"),
    ReaderUnderline("M6 16 L12 3 L18 16 M8 12 H16 M4 21 H20"),
    ReaderDashed("M6 16 L12 3 L18 16 M8 12 H16 M4 21 H7 M10 21 H13 M16 21 H20"),
    ReaderWavy("M6 16 L12 3 L18 16 M8 12 H16 M3 21 Q5 18 7 21 Q9 24 11 21 Q13 18 15 21 Q17 24 21 20"),
    ReaderHighlight("M3 2 H21 V22 H3 Z M6 18 L12 5 L18 18 M8 14 H16"),
    ReaderBookmark("M6 3 H18 V22 L12 17 L6 22 Z"),
    /** Filled: the page has a bookmark. */
    ReaderBookmarked("M7 3 H17 Q19 3 19 5 V21 L12 16.5 L5 21 V5 Q5 3 7 3 Z"),
    ReaderHandwriting("M8 3 H16 V16 L12 22 L8 16 Z M8 6 H16 M8 16 H16 M12 6 V16 M11 20 H13"),
    SplitCurrent("M3 4 H21 V20 H3 Z M12 4 V20 M6 8 H9 M6 12 H9 M15 8 H18 M15 12 H18"),
    SplitAnother("M2 3 H8 L11 6 V21 H2 Z M8 3 V6 H11 M14 3 H20 L23 6 V21 H14 Z M20 3 V6 H23 M4 10 H8 M4 14 H8 M16 10 H20 M16 14 H20"),
    SplitHandwriting("M3 3 H21 V21 H3 Z M6 7 H12 M6 11 H11 M6 15 H10 M14 17 L13 13 L17 6 L20 8 L16 17 Z"),
    SplitText("M3 3 H21 V21 H3 Z M6 7 H10 M6 11 H10 M6 15 H10 M12 7 H19 M15.5 7 V17"),
    SplitHorizontal("M3 3 H10 V21 H3 Z M14 3 H21 V21 H14 Z"),
    SplitVertical("M3 3 H21 V10 H3 Z M3 14 H21 V21 H3 Z"),
    LandscapeLeft("M3 4 H21 V20 H3 Z M8 8 V16 M8 12 H17 M17 10 V14"),
    LandscapeRight("M3 4 H21 V20 H3 Z M16 8 V16 M7 12 H16 M7 10 V14"),
    ReaderScroll("M4 2 V7 Q4 9 7 9 H17 Q20 9 20 7 V2 M4 22 V17 Q4 15 7 15 H17 Q20 15 20 17 V22"),
    /** A page alone at the right, beside the place of one that is not there. */
    ReaderBookCover("M12 3 H21 V21 H12 Z M15 8 H18 M5 3 H3 V5 M3 10 V14 M3 19 V21 H5 M8 3 H9 M8 21 H9"),
    ReaderLtr("M3 3 H21 V21 H3 Z M7 8 L9 6 V17 M14 7 H18 M14 11 H18 M14 15 H18"),
    ReaderRtl("M3 3 H21 V21 H3 Z M6 7 H10 M6 11 H10 M6 15 H10 M15 8 L17 6 V17"),
    PartsRows("M3 3 H21 V21 H3 Z M7 8 H17 L7 16 H17"),
    PartsRowsFromRight("M3 3 H21 V21 H3 Z M17 8 H7 L17 16 H7"),
    PartsColumns("M3 3 H21 V21 H3 Z M8 7 V17 L16 7 V17"),
    PartsColumnsFromRight("M3 3 H21 V21 H3 Z M16 7 V17 L8 7 V17"),
    ZoomIn("M16 10 A6 6 0 1 1 4 10 A6 6 0 1 1 16 10 M15 15 L21 21 M7 10 H13 M10 7 V13"),
    ZoomOut("M16 10 A6 6 0 1 1 4 10 A6 6 0 1 1 16 10 M15 15 L21 21 M7 10 H13"),
    MarqueeZoom("M3 8 V3 H8 M16 3 H21 V8 M3 16 V21 H8 M16 21 H21 V16 M16 11 A5 5 0 1 1 6 11 A5 5 0 1 1 16 11 M15 15 L20 20 M8 11 H14 M11 8 V14"),
    FitWidth("M3 3 H21 V21 H3 Z M9 9 L6 12 L9 15 M15 9 L18 12 L15 15"),
    Crop("M6 2 V18 H22 M2 6 H18 V22"),
    Back("M15 5 L8 12 L15 19 M8 12 H22"),
    Stamp("M9 3 H15 V8 Q15 10.5 13 11 V13 H19 Q21 13 21 15 V17 H3 V15 Q3 13 5 13 H11 V11 Q9 10.5 9 8 Z M5 20.5 H19"),
    Timer("M20 13 A8 8 0 1 1 4 13 A8 8 0 1 1 20 13 M12 9 V13 L14.5 15 M9.5 2.5 H14.5 M12 2.5 V5"),
    Dimension("M3 7 V17 M21 7 V17 M3 12 H21 M6 9 L3 12 L6 15 M18 9 L21 12 L18 15"),
    Code("M8 7 L3 12 L8 17 M16 7 L21 12 L16 17 M13.5 5 L10.5 19"),
    Pen("M8 19 V12 L12 3 L16 12 V19 Z M8 12 H16 M12 3 V13 M7 22 H17"),
    Pencil("M8 20 L7 15 L16 3 L21 7 L12 20 Z M7 15 L12 20 M14 6 L19 10 M7 20 L6 22 L10 21"),
    Marker("M5 21 L7 15 L16 3 L22 8 L13 19 L5 21 M7 15 L13 19 M14 6 L20 11 M4 23 H14"),
    Eraser("M3 15 L13 4 Q14 3 15 4 L21 10 Q22 11 21 12 L13 21 H9 Z M8 10 L17 17 M13 21 H22"),
    Scribble("M3 17 L8 5 L10 17 L15 5 L17 17 L21 7 M3 21.5 H21"),
    PartialEraser("M4 14 L13 4 L21 11 L13 20 H10 Z M8 10 L17 17 M3 22 H7 M11 22 H15 M19 22 H22"),
    LassoEraser("M7 18 C0 15 1 4 11 3 C24 2 25 17 15 19 M5 17 L9 22 M8 21 L11 16 M12 10 L16 6 L21 11 L17 15 Z"),
    RectangleSelect("M3 8 V3 H8 M16 3 H21 V8 M21 16 V21 H16 M8 21 H3 V16 M3 11 V13 M11 3 H13 M21 11 V13 M11 21 H13"),
    Rotate("M4 8 A8 8 0 1 1 4 16 M4 3 V8 H9"),
    Paste("M9 3 H15 V6 H9 Z M7 4.5 H5 V21 H19 V4.5 H17 M9 11 H15 M9 15 H13"),
    BringFront("M10 10 H21 V21 H10 Z M3 14 V3 H14 M3 7 H7 M7 3 V7"),
    SendBack("M3 3 H14 V14 H3 Z M17 10 H21 V21 H10 V17 M17 21 V17 H21"),
    RotateRight("M20 8 A8 8 0 1 0 20 16 M20 3 V8 H15"),
    FlipHorizontal("M12 2 V5 M12 8 V11 M12 14 V16 M12 19 V22 M9 6 L3 18 H9 Z M15 6 L21 18 H15 Z"),
    FlipVertical("M2 12 H5 M8 12 H11 M14 12 H16 M19 12 H22 M6 9 L18 3 V9 Z M6 15 L18 21 V15 Z"),
    Cut("M9 9 L21 21 M9 15 L21 3 M9 7 A3 3 0 1 1 3 7 A3 3 0 1 1 9 7 M9 17 A3 3 0 1 1 3 17 A3 3 0 1 1 9 17"),
    Undo("M8 5 L3 10 L8 15 M3 10 H14 Q21 10 21 17 V19"),
    Picture("M3 5 H21 V19 H3 Z M4 17 L9 12 L13 16 L16 14 L20 18"),
    LinkFile("M6 3 H14 L19 8 V21 H6 Z M14 3 V8 H19"),
    Globe("M20 12 A8 8 0 1 1 4 12 A8 8 0 1 1 20 12 M4 12 H20"),
    Redo("M16 5 L21 10 L16 15 M21 10 H10 Q3 10 3 17 V19"),
    Locate("M12 8 A4 4 0 1 1 12 16 A4 4 0 1 1 12 8 M12 2 V6 M12 18 V22 M2 12 H6 M18 12 H22"),
    Table("M3 5 H21 V19 H3 Z M3 10 H21 M3 14.5 H21 M9 5 V19 M15 5 V19"),
    Sticker("M12 3 A9 9 0 1 0 21 12 Q15 12 15 6 Q15 3 12 3 M8.5 10.5 V12 M13 10.5 V12 M8 15 Q11 18 14 15"),
    Sticky("M5 3 H19 V15 L15 21 H5 Z M15 21 V15 H19 M8 8 H16 M8 12 H13"),
    Ruler("M3 16 L16 3 L21 8 L8 21 Z M7 12 L9.5 14.5 M10 9 L12.5 11.5 M13 6 L15.5 8.5"),
    Previous("M14 7 L9 12 L14 17"),
    Next("M10 7 L15 12 L10 17"),
    Pages("M7 3 H20 V18 H7 Z M4 7 V21 H16 M10 7 H17 M10 10 H17 M10 13 H15"),
    /** The page manager: a grid of page thumbnails. */
    PageGrid("M3 3 H10 V10 H3 Z M14 3 H21 V10 H14 Z M3 14 H10 V21 H3 Z M14 14 H21 V21 H14 Z"),
    AddPage("M5 3 H15 L20 8 V21 H5 Z M15 3 V8 H20 M9 14 H16 M12.5 10.5 V17.5"),
    Save("M4 3 H17 L21 7 V21 H3 V3 Z M7 3 V10 H16 V3 M7 21 V14 H17 V21 M13 5 V8"),
    Saved("M4 12 L10 18 L21 6"),
    Expand("M3 9 V3 H9 M15 3 H21 V9 M21 15 V21 H15 M9 21 H3 V15"),
    Collapse("M9 3 V9 H3 M15 3 V9 H21 M21 15 H15 V21 M3 15 H9 V21"),
    Pressure("M3 20 V4 M3 20 H21 M5 18 C14 18 9 6 20 5"),
    More("M4 11 H5 V13 H4 Z M11 11 H12 V13 H11 Z M18 11 H19 V13 H18 Z"),
    Close("M6 6 L18 18 M18 6 L6 18"),
    Add("M12 4 V20 M4 12 H20"),
    /** Plus sized like [Next] (10 units tall) for the top-bar page controls. */
    PlusSmall("M12 7 V17 M7 12 H17"),
    Minus("M5 12 H19"),
    ToText("M3 7 V5 A2 2 0 0 1 5 3 H7 M17 3 H19 A2 2 0 0 1 21 5 V7 M21 17 V19 A2 2 0 0 1 19 21 H17 M7 21 H5 A2 2 0 0 1 3 19 V17 M8 8 H16 M12 8 V17"),
    Search("M16 10 A6 6 0 1 1 4 10 A6 6 0 1 1 16 10 M15 15 L21 21"),
    /** The mini browser: a globe; its page beside the note, as a small window, and the window's corner. */
    Screen("M4 3 H20 A2 2 0 0 1 22 5 V15 A2 2 0 0 1 20 17 H4 A2 2 0 0 1 2 15 V5 A2 2 0 0 1 4 3 M8 21 H16 M12 17 V21"),
    Web("M12 2 A10 10 0 1 0 12 22 A10 10 0 1 0 12 2 M2 12 H22 M12 2 C7 7 7 17 12 22 C17 17 17 7 12 2"),
    WebSplit("M3 4 H21 V20 H3 Z M12 4 V20"),
    Mistake("M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 M9 9 L15 15 M15 9 L9 15"),
    Rounds("M17 2 L21 6 L17 10 M3 11 V9 Q3 6 6 6 H21 M7 22 L3 18 L7 14 M21 13 V15 Q21 18 18 18 H3"),
    Memory("M9 18 H15 M10 22 H14 M8 14 Q5 11 6 7 Q8 2 12 2 Q16 2 18 7 Q19 11 16 14 V16 H8 Z"),
    SwapSides("M8 3 L4 7 L8 11 M4 7 H20 M16 21 L20 17 L16 13 M20 17 H4"),
    Check("M5 12 L10 17 L20 7"),
    PanelTopClose("M3 3 H21 V21 H3 Z M3 9 H21 M9 16 L12 13 L15 16"),
    Down("M6 9 L12 15 L18 9"),
    Video("M4 6.5 H14 Q15.5 6.5 15.5 8 V16 Q15.5 17.5 14 17.5 H4 Q2.5 17.5 2.5 16 V8 Q2.5 6.5 4 6.5 Z M15.5 10.8 L21.5 7.5 V16.5 L15.5 13.2"),
    /** A written line that slants, and the one it becomes. */
    Straighten("M3 11 L5.5 5.5 L8 10 L10.5 4.5 L13 9 L15.5 3.5 L18 7.5 M3 19 H21 M17.5 15.5 L21 19 L17.5 22.5"),
    /** Folds a note, or opens it. */
    FoldNote("M7 3.5 L12 8.5 L17 3.5 M7 20.5 L12 15.5 L17 20.5 M4 12 H20"),
    PanelLeftClose("M3 3 H21 V21 H3 Z M9 3 V21 M16 9 L13 12 L16 15"),
    PanelLeftOpen("M3 3 H21 V21 H3 Z M9 3 V21 M14 9 L17 12 L14 15"),
    PanelRightClose("M3 3 H21 V21 H3 Z M15 3 V21 M8 9 L11 12 L8 15"),
    PanelRightOpen("M3 3 H21 V21 H3 Z M15 3 V21 M10 9 L7 12 L10 15"),
    MoveSideways("M3 12 H21 M7 8 L3 12 L7 16 M17 8 L21 12 L17 16"),
    ToolCase("M3 8 H21 V20 H3 Z M9 8 V4 H15 V8 M3 13 H21"),
    WebWindow("M3 4 H21 V20 H3 Z M12 12 H18 V17 H12 Z"),
    WebStop("M6 6 H18 V18 H6 Z"),
    Chat("M4 5 H20 V17 H12 L7 21 V17 H4 Z"),
    Send("M12 20 V5 M6 11 L12 5 L18 11"),
    Keyboard("M3 6 H21 V18 H3 Z M7 10 H8 M11 10 H12 M15 10 H16 M8 14 H16"),
    ResizeCorner("M20 8 L8 20 M20 15 L15 20"),
    Forward("M5 12 H19 M12 5 L19 12 L12 19"),
    /** Letters over a wavy line. */
    Spelling("M4 14 L8 4 L12 14 M5.5 10.5 H10.5 M15 14 V4 H18 A2.5 2.5 0 0 1 18 9 H15 M18 9 A2.5 2.5 0 0 1 18 14 H15 M3 19 Q5 17 7 19 T11 19 T15 19 T19 19 L21 18"),
    Trash("M4 6 H20 M9 6 V3 H15 V6 M6 6 L7 21 H17 L18 6 M10 10 V17 M14 10 V17"),
    Rename("M4 20 L5 15 L17 3 L21 7 L9 19 Z M14 6 L18 10 M13 21 H22"),
    Tools("M4 5 H20 M4 12 H20 M4 19 H20 M8 2 V8 M16 9 V15 M10 16 V22"),
    Library("M3 4 H8 V21 H3 Z M10 4 H15 V21 H10 Z M17 5 L21 4 L24 20 L20 21 Z"),
    Paper("M5 2 H16 L21 7 V22 H5 Z M16 2 V7 H21"),
    Template("M3 3 H21 V21 H3 Z M3 9 H21 M3 15 H21 M9 3 V21 M15 3 V21"),
    Layers("M2 8 L12 2 L22 8 L12 14 Z M3 13 L12 19 L21 13 M3 18 L12 23 L21 18"),
    Shapes("M3 3 H15 V15 H3 Z M21 16 A6 6 0 1 1 9 16 A6 6 0 1 1 21 16"),
    Lasso("M6 17 C-2 10 4 3 12 3 C24 3 25 17 14 18 C5 19 3 14 8 12 C13 11 14 18 8 22"),
    // Tilted paint pail with a clear open rim, handle, and falling drop.
    Fill("M16.56 8.94 L7.62 0 L6.21 1.41 L8.59 3.79 L3.44 8.94 C2.85 9.53 2.85 10.48 3.44 11.06 L8.94 16.56 C9.53 17.15 10.48 17.15 11.06 16.56 L16.56 11.06 C17.15 10.48 17.15 9.53 16.56 8.94 Z M5.21 10 L10 5.21 L14.79 10 Z M20 12 C20 12 17.5 15 17.5 16.5 C17.5 19.8 22.5 19.8 22.5 16.5 C22.5 15 20 12 20 12 Z"),
    Eyedropper("M14 3 L21 10 M16 2 L22 8 L18 12 L12 6 Z M13 7 L3 17 V21 H7 L17 11 M5 17 L7 19"),
    /** An open book (Lucide): an eye beside pens said "show or hide". */
    ReaderRead("M12 7 V21 M3 4 H8 L12 7 L16 4 H21 V18 H15 L12 21 L9 18 H3 Z"),
    Visibility("M2 12 C5 5 19 5 22 12 C19 19 5 19 2 12 Z M12 9 A3 3 0 1 0 12 15 A3 3 0 1 0 12 9"),
    VisibilityOff("M3 3 L21 21 M10 6 C14 5 19 7 22 12 C21 14 20 15 18 16 M6 7 C4 8 3 10 2 12 C5 18 12 20 17 18 M10 10 A3 3 0 0 0 14 14"),
    // Study: a mortarboard; covers: a dashed box with a pointer; practice: a tap; cards: a stack. Lucide draws them (see [lucide]).
    Study("M2 9 L12 4 L22 9 L12 14 Z M6 11 V16 C8 18 16 18 18 16 V11 M22 9 V15"),
    CoverBox("M4 4 H20 V20 H4 Z"),
    Practice("M9 9 L19 13 L14 14 L12 19 Z"),
    Cards("M7 7 H19 V19 H7 Z M5 17 V5 H17"),
    Lock("M5 10 H19 V21 H5 Z M8 10 V7 A4 4 0 0 1 16 7 V10 M12 14 V17"),
    LockOpen("M5 10 H19 V21 H5 Z M8 10 V7 A4 4 0 0 1 16 7 M12 14 V17"),
    Connector("M3 5 H12 Q15 5 15 8 V19 M11 15 L15 19 L19 15"),
    Text("M3 4 H21 M12 4 V21 M8 21 H16"),
    Insert("M9 8 L15 2 C19 -1 24 4 20 8 L10 19 C5 24 -1 18 4 13 L14 3 M8 15 L17 6"),
    Share("M15 3 L21 9 L15 15 M21 9 H12 Q6 9 6 15 M5 4 H2 V22 H20 V18"),
    Zoom("M16 10 A6 6 0 1 1 4 10 A6 6 0 1 1 16 10 M15 15 L21 21 M7 10 H13 M10 7 V13"),
    Hand("M7 13 V5 Q9 2 11 5 V11 V3 Q13 0 15 3 V11 V5 Q17 2 19 5 V13 V9 Q22 7 22 11 V16 Q22 22 15 22 H12 L4 15 Q2 11 6 13 L9 16"),
    Calendar("M5.5 5.5 H18.5 A1.5 1.5 0 0 1 20 7 V18.5 A1.5 1.5 0 0 1 18.5 20 H5.5 A1.5 1.5 0 0 1 4 18.5 V7 A1.5 1.5 0 0 1 5.5 5.5 M4 10 H20 M8.5 3.5 V7.5 M15.5 3.5 V7.5"),
    Tag("M3 3 H12 L22 13 L13 22 L3 12 Z M7 7 H8 V8 H7 Z"),
    Flip("M12 2 V22 M8 5 L2 19 H8 Z M16 5 L22 19 H16 Z"),
    Copy("M9 8 H18 Q20 8 20 10 V20 Q20 22 18 22 H9 Q7 22 7 20 V10 Q7 8 9 8 Z M15 4 H5 Q3 4 3 6 V17 M10 12 H17 M10 16 H17"),
    Border("M4 4 H20 V20 H4 Z M3 23 H21 M6 9 H18"),
    Microphone("M8 5 A4 4 0 0 1 16 5 V11 A4 4 0 0 1 8 11 Z M5 10 V12 A7 7 0 0 0 19 12 V10 M12 19 V23 M8 23 H16"),
    Clock("M12 2 A10 10 0 1 1 12 22 A10 10 0 1 1 12 2 M12 6 V12 L16 14"),
    // Lucide square-arrow-left-exit: leave the notebook for the library (the bundled Lucide version has no such icon).
    // Lucide pencil-sparkles (ISC), also missing from the bundled version.
    Beautify("M10 3 H8 M15.007 5.008 L18.994 8.994 M20 15 V19 M21.174 6.813 A2.82 2.82 0 0 0 17.188 2.826 L3.842 16.175 A2 2 0 0 0 3.342 17.005 L2.021 21.357 A0.5 0.5 0 0 0 2.644 21.979 L6.997 20.659 A2 2 0 0 0 7.827 20.162 Z M22 17 H18 M4 5 V9 M6 7 H2 M9 2 V4"),
    Laser("M4 17 L14 7 L18 11 L8 21 Z M11 10 L15 14 M18 5 L20 3 M20 9 H23 M15 4 V1"),
    Scan("M4 8 V4 H8 M16 4 H20 V8 M20 16 V20 H16 M8 20 H4 V16 M4 12 H20"),
    Listen("M4 10 V14 H7 L12 18 V6 L7 10 Z M16 8 A6 6 0 0 1 16 16"),
    Transcript("M4 9 V15 M8 6 V18 M12 9 V15 M15 8 H21 M15 12 H21"),
    Play("M7 4 L19 12 L7 20 Z"),
    Pause("M8 5 V19 M16 5 V19"),
    Camera("M3 7 H7 L9 4 H15 L17 7 H21 V20 H3 Z M12 10 A3.5 3.5 0 1 0 12 17 A3.5 3.5 0 1 0 12 10"),
    HomeBack("M13 12 H3 M3 17.67 V19 A2 2 0 0 0 5 21 H19 A2 2 0 0 0 21 19 V5 A2 2 0 0 0 19 3 H5 A2 2 0 0 0 3 5 V6.33 M7 8 L3 12 L7 16"),
}

/**
 * Actions and tools use Folio's icon pack ([FolioIcons]), then Lucide for signs the pack lacks; the rest (eraser
 * kinds, reader underline styles, split layouts, page fitting) keep their custom paths. [InkIcon.path] stays for the canvas-drawn action bar.
 */
internal val InkIcon.lucide: ImageVector?
    get() = when (this) {
        InkIcon.Back -> FolioIcons.Back
        InkIcon.ReaderRead -> Lucide.BookOpen
        InkIcon.Previous -> Lucide.ChevronLeft
        InkIcon.Next -> Lucide.ChevronRight
        InkIcon.Close -> FolioIcons.Close
        InkIcon.More -> FolioIcons.More
        InkIcon.Add, InkIcon.PlusSmall -> FolioIcons.Plus
        InkIcon.Minus -> Lucide.Minus
        InkIcon.Camera -> FolioIcons.Camera
        InkIcon.Scan -> FolioIcons.Scan
        InkIcon.Listen -> FolioIcons.Listen
        InkIcon.Transcript -> FolioIcons.Transcript
        InkIcon.Play -> Lucide.Play
        InkIcon.Pause -> Lucide.Pause
        InkIcon.Search -> FolioIcons.Search
        InkIcon.Calendar -> FolioIcons.Calendar
        InkIcon.Picture -> FolioIcons.Image
        InkIcon.LinkFile -> FolioIcons.File
        InkIcon.Globe -> FolioIcons.Globe
        InkIcon.Trash -> FolioIcons.Trash
        InkIcon.Rename -> FolioIcons.Rename
        InkIcon.Copy -> FolioIcons.Copy
        InkIcon.Cut -> FolioIcons.Cut
        InkIcon.Paste -> FolioIcons.Paste
        InkIcon.Share -> FolioIcons.Share
        InkIcon.Tag -> FolioIcons.Tag
        InkIcon.Undo -> FolioIcons.Undo
        InkIcon.Redo -> FolioIcons.Redo
        InkIcon.Web -> FolioIcons.Globe
        InkIcon.WebSplit -> Lucide.Columns2
        InkIcon.Mistake -> Lucide.CircleX
        InkIcon.Rounds -> Lucide.Repeat
        InkIcon.Memory -> Lucide.Brain
        InkIcon.SwapSides -> Lucide.ArrowLeftRight
        InkIcon.MoveSideways -> Lucide.MoveHorizontal
        InkIcon.Check -> Lucide.Check
        InkIcon.Chat -> Lucide.MessageCircle
        InkIcon.Send -> Lucide.ArrowUp
        InkIcon.Keyboard -> Lucide.Keyboard
        InkIcon.PanelTopClose -> Lucide.PanelTopClose
        InkIcon.Down -> Lucide.ChevronDown
        InkIcon.PanelLeftClose -> Lucide.PanelLeftClose
        InkIcon.PanelLeftOpen -> Lucide.PanelLeftOpen
        InkIcon.PanelRightClose -> Lucide.PanelRightClose
        InkIcon.PanelRightOpen -> Lucide.PanelRightOpen
        InkIcon.ToolCase -> Lucide.ToolCase
        InkIcon.WebWindow -> Lucide.PictureInPicture2
        InkIcon.Forward -> Lucide.ArrowRight
        InkIcon.Save -> Lucide.Save
        InkIcon.Saved -> FolioIcons.Check
        InkIcon.Clock -> FolioIcons.Recent
        InkIcon.Microphone -> FolioIcons.Record
        InkIcon.Text -> FolioIcons.Text
        InkIcon.Insert -> Lucide.Paperclip
        InkIcon.Table -> FolioIcons.Table
        InkIcon.Sticker -> FolioIcons.Sticker
        InkIcon.Sticky -> FolioIcons.Sticky
        InkIcon.Ruler -> FolioIcons.Ruler
        InkIcon.Layers -> FolioIcons.Layers
        InkIcon.Shapes -> FolioIcons.Shapes
        InkIcon.Eyedropper -> FolioIcons.Dropper
        InkIcon.Hand -> Lucide.Hand
        InkIcon.Zoom, InkIcon.ZoomIn -> FolioIcons.ZoomIn
        InkIcon.ZoomOut -> FolioIcons.ZoomOut
        InkIcon.Crop -> Lucide.Crop
        InkIcon.Rotate -> Lucide.RotateCcw
        InkIcon.RotateRight -> Lucide.RotateCw
        InkIcon.FlipHorizontal -> Lucide.FlipHorizontal2
        InkIcon.FlipVertical -> Lucide.FlipVertical2
        InkIcon.BringFront -> FolioIcons.Front
        InkIcon.SendBack -> FolioIcons.Behind
        InkIcon.Expand -> Lucide.Maximize2
        InkIcon.Collapse -> Lucide.Minimize2
        InkIcon.Pages -> FolioIcons.Pages
        InkIcon.PageGrid -> FolioIcons.Grid
        InkIcon.AddPage -> FolioIcons.PageAdd
        InkIcon.Tools -> Lucide.SlidersHorizontal
        InkIcon.Library -> FolioIcons.Library
        InkIcon.Locate -> Lucide.LocateFixed
        InkIcon.Lock -> Lucide.Lock
        InkIcon.LockOpen -> Lucide.LockOpen
        InkIcon.Visibility -> FolioIcons.Show
        InkIcon.VisibilityOff -> FolioIcons.Hide
        InkIcon.Study -> Lucide.GraduationCap
        InkIcon.CoverBox -> Lucide.SquareDashedMousePointer
        InkIcon.Practice -> Lucide.MousePointerClick
        InkIcon.Cards -> FolioIcons.Flashcards
        InkIcon.ReaderBookmark -> FolioIcons.Bookmark
        InkIcon.ReaderHighlight -> FolioIcons.Highlight
        InkIcon.ReaderTabList -> FolioIcons.List
        InkIcon.Laser -> FolioIcons.Laser
        InkIcon.Beautify -> FolioIcons.Beautify
        InkIcon.Stamp -> FolioIcons.Stamp
        InkIcon.Timer -> FolioIcons.Timer
        InkIcon.Code -> FolioIcons.Code
        InkIcon.Connector -> FolioIcons.Connector
        InkIcon.Pressure -> FolioIcons.Pressure
        InkIcon.Template -> FolioIcons.Template
        InkIcon.Lasso -> FolioIcons.Lasso
        InkIcon.Fill -> FolioIcons.Fill
        InkIcon.ReaderUnderline -> FolioIcons.Underline
        InkIcon.SplitCurrent -> FolioIcons.Split
        else -> null
    }

@Composable
internal fun InkSymbol(icon: InkIcon, modifier: Modifier = Modifier, color: Color = ChromeInk) {
    icon.lucide?.let { return LucideGlyph(it, modifier.size(22.dp), color) }
    val path = remember(icon) { PathParser().parsePathString(icon.path).toPath() }
    Canvas(modifier.size(22.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            if (icon == InkIcon.Fill || icon == InkIcon.ReaderBookmarked) {
                path.fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
                drawPath(path, color)
            } else drawPath(path, color, style = Stroke(1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun InkToolButton(
    icon: InkIcon,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    tint: Color = ChromeInk,
    // Test tags stay English: pass the English label here when [label] is translated.
    tag: String = label,
) {
    Box(
        modifier.testTag("action-${stableControlSlug(tag)}").size(buttonSize).clip(RoundedCornerShape(4.dp))
            .background(if (selected) FolioColors.ChromeLine else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label; this.selected = selected },
        contentAlignment = Alignment.Center,
    ) { InkSymbol(icon, Modifier.size(iconSize), color = if (enabled) tint else FolioColors.Disabled) }
}

/** Runs after a rail tool is tapped: the More panel, which shows the tools not on the bar, uses it to close itself. */
internal val LocalAfterRailTool = androidx.compose.runtime.staticCompositionLocalOf<() -> Unit> { {} }

/** True in the All tools panel, where each tool is a tile instead of a button of the bar. */
internal val LocalRailAsTile = androidx.compose.runtime.staticCompositionLocalOf { false }

/** True for the tools that are on, shown in the pen bar while their own buttons are at the side: an icon alone, lit. */
internal val LocalRailAsSign = androidx.compose.runtime.staticCompositionLocalOf { false }

/** True in the toolbar of Focus mode: an icon alone, lit while its tool is on. */
internal val LocalRailAsIcon = androidx.compose.runtime.staticCompositionLocalOf { false }

/** The test tag of a rail button. Study keeps the tag it had with the old eye icon, because saved flows and tests use it. */
private fun InkIcon.railTag() = "rail-" + if (this == InkIcon.Study) "visibilityoff" else name.lowercase(Locale.ROOT)

/** How wide the tools at the side stand; a longer name is cut. */
internal val RailWidth = 48.dp

@Composable
internal fun InkRailButton(icon: InkIcon, label: String, onClick: () -> Unit, selected: Boolean = false, tag: String = icon.railTag(),
    /** Drawn instead of [icon], such as the chosen shape. */ symbol: @Composable (Color) -> Unit = { InkSymbol(icon, color = it) }) {
    val sign = LocalRailAsSign.current
    val lit = sign || selected
    if (sign || LocalRailAsIcon.current) return Box(Modifier.testTag(tag.replace("rail-", if (sign) "on-" else "focus-")).size(if (sign) BarSlot else 44.dp).clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label; this.selected = selected }.padding(3.dp).background(if (lit) FolioColors.AccentSoft else Color.Transparent, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) { symbol(if (lit) FolioColors.SageStrong else ChromeInk) }
    val after = LocalAfterRailTool.current
    val tile = LocalRailAsTile.current
    Column(
        Modifier.testTag(tag).then(if (tile) Modifier.fillMaxWidth().height(76.dp) else Modifier.width(RailWidth).height(51.dp)).clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button) { onClick(); after() }
            .semantics(mergeDescendants = true) { contentDescription = label; this.selected = selected }
            // The mark of the chosen one keeps off the edges of its bar; the whole button takes the tap.
            .padding(vertical = if (tile) 0.dp else 3.dp).background(if (selected) FolioColors.Well else Color.Transparent, RoundedCornerShape(12.dp)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = if (tile) Arrangement.spacedBy(5.dp) else Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        if (tile) Spacer(Modifier.height(8.dp))
        symbol(ChromeInk)
        // A tight line height keeps the label right under the icon.
        Text(label, Modifier.padding(horizontal = 1.dp), color = ChromeInk, textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = if (tile) 12.sp else 10.5.sp, autoSize = if (tile) null else androidx.compose.foundation.text.TextAutoSize.StepBased(8.5.sp, 10.5.sp, .25.sp), lineHeight = if (tile) 15.sp else 13.sp, maxLines = if (tile) 2 else 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** The width of a [ChromeDivider] and what is around it. */
internal val ChromeDividerRoom = 7.dp

@Composable
internal fun ChromeDivider() {
    Box(Modifier.padding(horizontal = 3.dp).width(1.dp).height(24.dp).background(ChromeLine))
}

@Composable
internal fun PaperThumbnail(strokes: List<InkStroke>, modifier: Modifier = Modifier) {
    Canvas(modifier.background(FolioColors.Page).border(1.dp, ChromeLine)) {
        strokes.forEach { stroke ->
            val points = stroke.points
            val ink = Color(stroke.color)
            if (points.size == 1) {
                val p = points.first()
                drawCircle(ink, 0.8.dp.toPx(), Offset(p.x * size.width, p.y * size.height))
            }
            for (i in 1 until points.size) {
                val a = points[i - 1]
                val b = points[i]
                drawLine(ink, Offset(a.x * size.width, a.y * size.height), Offset(b.x * size.width, b.y * size.height),
                    (stroke.width * size.width / 600f).coerceAtLeast(0.7f), cap = StrokeCap.Round)
            }
        }
    }
}

internal fun stableControlSlug(value: String) = value.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-')

internal fun <T> reorderByDrag(items: List<T>, fromId: String, direction: Int, id: (T) -> String): List<T> {
    if (direction == 0) return items
    val from = items.indexOfFirst { id(it) == fromId }
    val to = (from + direction).coerceIn(0, items.lastIndex)
    if (from < 0 || from == to) return items
    return items.toMutableList().apply { add(to, removeAt(from)) }
}

/** Fades the start/end edge of a horizontal list when more items can scroll in from that side. */
internal fun Modifier.horizontalFadeEdges(state: androidx.compose.foundation.gestures.ScrollableState, enabled: Boolean, fade: Dp = 10.dp): Modifier =
    if (!enabled) this else graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val width = fade.toPx()
        if (state.canScrollBackward) drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent, FolioColors.Scrim), 0f, width),
            size = androidx.compose.ui.geometry.Size(width, size.height), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        if (state.canScrollForward) drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(FolioColors.Scrim, Color.Transparent), size.width - width, size.width),
            topLeft = Offset(size.width - width, 0f), size = androidx.compose.ui.geometry.Size(width, size.height), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
    }

