package com.allient.folio

import androidx.compose.runtime.Composable
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

// Display names for the built-in template catalog and infinite paper. The IDs (and the English names kept next to
// them) are stored and compared; only these labels are translated. Unknown IDs fall back to the stored English name.

internal fun templateNameRes(id: String): StringResource? = when (id) {
    "blank" -> Res.string.template_blank; "lined" -> Res.string.template_lined; "wide-ruled" -> Res.string.template_wide_ruled
    "margin-ruled" -> Res.string.template_margin_ruled
    "grid" -> Res.string.template_grid; "big-grid" -> Res.string.template_big_grid; "dots" -> Res.string.template_dots
    "graph" -> Res.string.template_graph; "hex-grid" -> Res.string.template_hex_grid; "todo" -> Res.string.template_todo
    "todo-daily" -> Res.string.template_todo_daily; "daily" -> Res.string.template_daily; "time-block" -> Res.string.template_time_block
    "weekly" -> Res.string.template_weekly; "monthly" -> Res.string.template_monthly; "habit" -> Res.string.template_habit
    "priority" -> Res.string.template_priority; "meeting" -> Res.string.template_meeting; "project" -> Res.string.template_project
    "kanban" -> Res.string.template_kanban; "cornell" -> Res.string.template_cornell; "lecture" -> Res.string.template_lecture
    "reading" -> Res.string.template_reading; "revision" -> Res.string.template_revision; "vocabulary" -> Res.string.template_vocabulary
    "lab" -> Res.string.template_lab; "math-grid" -> Res.string.template_math_grid; "english" -> Res.string.template_english
    "isometric" -> Res.string.template_isometric; "music" -> Res.string.template_music; "storyboard" -> Res.string.template_storyboard
    "comic" -> Res.string.template_comic; "mind-map" -> Res.string.template_mind_map; "sketch" -> Res.string.template_sketch
    "custom-grid" -> Res.string.template_custom_grid; "custom-ruled" -> Res.string.template_custom_ruled; "custom-dots" -> Res.string.template_custom_dots
    "cornell-square" -> Res.string.template_cornell_square
    "reading-journal" -> Res.string.template_reading_journal
    "error-book" -> Res.string.template_error_book
    CardPaper.ID -> Res.string.template_study_cards
    "class-schedule" -> Res.string.template_class_schedule
    "yearly" -> Res.string.template_yearly
    "task-planner" -> Res.string.template_task_planner
    "day-plan" -> Res.string.template_day_plan
    "time-matrix" -> Res.string.template_time_matrix
    "legal-ruled" -> Res.string.template_legal_ruled
    "essay" -> Res.string.template_essay
    "field-grid" -> Res.string.template_field_grid
    "four-line" -> Res.string.template_four_line
    "meeting-minutes" -> Res.string.template_meeting_minutes
    "swot" -> Res.string.template_swot
    "guitar-tab" -> Res.string.template_guitar_tab
    "court-football" -> Res.string.template_court_football
    "court-basketball" -> Res.string.template_court_basketball
    "court-tennis" -> Res.string.template_court_tennis
    "ecg" -> Res.string.template_ecg
    "soap" -> Res.string.template_soap
    "history-physical" -> Res.string.template_history_physical
    "drug-cards" -> Res.string.template_drug_cards
    "differential" -> Res.string.template_differential
    "anatomy-labels" -> Res.string.template_anatomy_labels
    "lab-fishbones" -> Res.string.template_lab_fishbones
    "rotation-log" -> Res.string.template_rotation_log
    "wireframe-phone" -> Res.string.template_wireframe_phone
    "wireframe-tablet" -> Res.string.template_wireframe_tablet
    "wireframe-desktop" -> Res.string.template_wireframe_desktop
    "wireframe-watch" -> Res.string.template_wireframe_watch
    "crazy-8s" -> Res.string.template_crazy_eights
    "journey-map" -> Res.string.template_journey_map
    "persona" -> Res.string.template_persona
    "user-flow" -> Res.string.template_user_flow
    "usability-test" -> Res.string.template_usability_test
    "design-critique" -> Res.string.template_design_critique
    "system-design" -> Res.string.template_system_design
    "database-tables" -> Res.string.template_database_tables
    "api-sheet" -> Res.string.template_api_sheet
    "bug-report" -> Res.string.template_bug_report
    "standup" -> Res.string.template_standup
    "retrospective" -> Res.string.template_retrospective
    "perspective-one" -> Res.string.template_perspective_one
    "perspective-two" -> Res.string.template_perspective_two
    "scale-grid" -> Res.string.template_scale_grid
    "title-block" -> Res.string.template_title_block
    "elevation-sheet" -> Res.string.template_elevation_sheet
    "site-analysis" -> Res.string.template_site_analysis
    "lesson-plan" -> Res.string.template_lesson_plan
    "seating-chart" -> Res.string.template_seating_chart
    "grading-grid" -> Res.string.template_grading_grid
    "engineering-paper" -> Res.string.template_engineering_paper
    "log-graph" -> Res.string.template_log_graph
    "polar-graph" -> Res.string.template_polar_graph
    "coordinate-plane" -> Res.string.template_coordinate_plane
    "chord-boxes" -> Res.string.template_chord_boxes
    "drum-staff" -> Res.string.template_drum_staff
    "case-notes" -> Res.string.template_case_notes
    "client-intake" -> Res.string.template_client_intake
    "action-items" -> Res.string.template_action_items
    else -> null
}

internal fun templateCategoryRes(category: String): StringResource? = when (category) {
    "All" -> Res.string.template_category_all; "Recent" -> Res.string.template_category_recent; "General" -> Res.string.template_category_general
    "Planner" -> Res.string.template_category_planner; "Work" -> Res.string.template_category_work; "Learn" -> Res.string.template_category_learn
    "Art" -> Res.string.template_category_art; "Custom" -> Res.string.template_category_custom; "Recommended" -> Res.string.template_category_recommended
    "Write" -> Res.string.template_category_write; "Medical" -> Res.string.template_category_medical
    "Design" -> Res.string.template_category_design; "Code" -> Res.string.template_category_code; "Architecture" -> Res.string.template_category_architecture
    "Teaching" -> Res.string.template_category_teaching; "Science" -> Res.string.template_category_science; "Music" -> Res.string.template_category_music
    else -> null
}

/** The heading printed at the top of a template preview, or null for templates without one. */
internal fun templateHeadingRes(id: String): StringResource? = when (id) {
    "todo" -> Res.string.template_heading_todo; "meeting" -> Res.string.template_heading_meeting; "daily" -> Res.string.template_heading_daily
    "weekly" -> Res.string.template_heading_weekly; "project" -> Res.string.template_heading_project; "cornell" -> Res.string.template_heading_cornell
    "lecture" -> Res.string.template_heading_lecture; "reading" -> Res.string.template_heading_reading; "time-block" -> Res.string.template_heading_time_block
    "monthly" -> Res.string.template_heading_monthly; "habit" -> Res.string.template_heading_habit; "priority" -> Res.string.template_heading_priority
    "kanban" -> Res.string.template_heading_kanban; "revision" -> Res.string.template_heading_revision; "vocabulary" -> Res.string.template_heading_vocabulary
    "lab" -> Res.string.template_heading_lab; "comic" -> Res.string.template_heading_comic; "mind-map" -> Res.string.template_heading_mind_map
    "sketch" -> Res.string.template_heading_sketch
    else -> null
}

internal fun infinitePaperPatternRes(id: String): StringResource? = when (id) {
    "blank" -> Res.string.template_paper_blank; "graph" -> Res.string.template_paper_graph; "grid" -> Res.string.template_paper_grid
    "lines" -> Res.string.template_paper_lines; "dots" -> Res.string.template_paper_dots; "sheet" -> Res.string.template_paper_sheet
    else -> null
}

internal fun infinitePaperColorRes(id: String): StringResource? = when (id) {
    "white" -> Res.string.template_paper_white; "beige" -> Res.string.template_paper_beige; "dark" -> Res.string.template_paper_dark
    else -> null
}

@Composable
private fun label(res: StringResource?, fallback: String) = res?.let { stringResource(it) } ?: fallback

/** Translated name of a built-in page template. */
@Composable
fun templateName(template: NotebookTemplate): String = label(templateNameRes(template.id), template.name)

/** Translated name of a template by ID, or [fallback] for an unknown ID. */
@Composable
fun templateName(id: String, fallback: String = id): String = label(templateNameRes(id), fallback)

/** Translated name of a [NotebookTemplateCatalog.categories] entry. */
@Composable
fun templateCategoryName(category: String): String = label(templateCategoryRes(category), category)

@Composable
fun templateHeading(id: String): String = templateHeadingRes(id)?.let { stringResource(it) }.orEmpty()

/** Translated name of an [InfinitePaper.patterns] ID. */
@Composable
fun infinitePaperPatternName(id: String): String = label(infinitePaperPatternRes(id), InfinitePaper.patterns.firstOrNull { it.first == id }?.second ?: id)

internal fun paperPresetRes(id: String): StringResource? = when (id.uppercase()) {
    "WHITE" -> Res.string.template_paper_white; "BEIGE" -> Res.string.template_paper_beige; "DARK" -> Res.string.template_paper_dark
    "#ECECEC" -> Res.string.paper_light_grey; "#FFF9D6" -> Res.string.paper_cream; "#E4F2E4" -> Res.string.paper_pale_green
    "#E3EEF8" -> Res.string.paper_pale_blue; "#FBE6EA" -> Res.string.paper_pale_pink; "#111111" -> Res.string.paper_black
    else -> null
}

/** Name of a paper colour as stored or as a menu id: a preset's translated name, else the "#RRGGBB" itself. */
@Composable
fun paperColourName(id: String): String = label(paperPresetRes(id.ifEmpty { "white" }), id.uppercase())

/** Translated name of an [InfinitePaper.colors] ID. */
@Composable
fun infinitePaperColorName(id: String): String = label(infinitePaperColorRes(id), InfinitePaper.colors.firstOrNull { it.first == id }?.second ?: id)
