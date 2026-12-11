package com.allient.folio

/** Built-in page layouts. IDs are persisted in NotebookPage.template; keep existing IDs stable. [name] and the categories are
 * English IDs and fallbacks: the UI shows [templateName] and [templateCategoryName]. */
data class NotebookTemplate(val id: String, val name: String, val category: String)

object NotebookTemplateCatalog {
    /** The editor's template panel: everything, what this notebook used lately, then the shelves. */
    val categories = listOf("All", "Recent", "General", "Learn", "Planner", "Write", "Work", "Art", "Medical", "Design", "Code", "Architecture", "Teaching", "Science", "Music")

    /** The ids the New note sheet shows first, in this order. */
    private val recommended = listOf("blank", "lined", "margin-ruled", "grid", "dots", "cornell", "daily", "weekly", "todo", "meeting", "mind-map", "music")

    val all = listOf(
        NotebookTemplate("blank", "Blank", "General"),
        NotebookTemplate("lined", "Ruled", "General"),
        NotebookTemplate("margin-ruled", "Margin ruled", "General"),
        NotebookTemplate("wide-ruled", "Wide ruled", "General"),
        NotebookTemplate("grid", "Square grid", "General"),
        NotebookTemplate("big-grid", "Large grid", "General"),
        NotebookTemplate("dots", "Dot grid", "General"),
        NotebookTemplate("graph", "Graph paper", "General"),
        NotebookTemplate("hex-grid", "Hexagonal grid", "General"),
        NotebookTemplate("todo", "To-do list", "Planner"),
        NotebookTemplate("todo-daily", "Daily to-do", "Planner"),
        NotebookTemplate("daily", "Daily planner", "Planner"),
        NotebookTemplate("time-block", "Time blocking", "Planner"),
        NotebookTemplate("weekly", "Weekly planner", "Planner"),
        NotebookTemplate("monthly", "Monthly planner", "Planner"),
        NotebookTemplate("habit", "Habit tracker", "Planner"),
        NotebookTemplate("priority", "Priority matrix", "Planner"),
        NotebookTemplate("meeting", "Meeting notes", "Work"),
        NotebookTemplate("project", "Project planner", "Work"),
        NotebookTemplate("kanban", "Kanban board", "Work"),
        NotebookTemplate("cornell", "Cornell notes", "Learn"),
        NotebookTemplate("lecture", "Lecture notes", "Learn"),
        NotebookTemplate("reading", "Reading log", "Learn"),
        NotebookTemplate("revision", "Revision notes", "Learn"),
        NotebookTemplate("vocabulary", "Vocabulary list", "Learn"),
        NotebookTemplate("lab", "Lab report", "Learn"),
        NotebookTemplate("math-grid", "Math grid", "Learn"),
        NotebookTemplate("english", "English practice", "Write"),
        NotebookTemplate("isometric", "Isometric grid", "Art"),
        NotebookTemplate("music", "Music staff", "Music"),
        NotebookTemplate("storyboard", "Storyboard", "Art"),
        NotebookTemplate("comic", "Comic panels", "Art"),
        NotebookTemplate("mind-map", "Mind map", "Art"),
        NotebookTemplate("sketch", "Sketch page", "Art"),
        NotebookTemplate("cornell-square", "Square Cornell", "Learn"),
        NotebookTemplate("reading-journal", "Reading journal", "Learn"),
        NotebookTemplate("error-book", "Error book", "Learn"),
        NotebookTemplate("class-schedule", "Class schedule", "Learn"),
        NotebookTemplate("yearly", "Yearly planner", "Planner"),
        NotebookTemplate("task-planner", "Task planner", "Planner"),
        NotebookTemplate("time-matrix", "Time matrix", "Planner"),
        NotebookTemplate("legal-ruled", "Legal ruled", "Write"),
        NotebookTemplate("essay", "Essay paper", "Write"),
        NotebookTemplate("field-grid", "Field grid", "Write"),
        NotebookTemplate("four-line", "Four-line writing", "Write"),
        NotebookTemplate("meeting-minutes", "Meeting minutes", "Work"),
        NotebookTemplate("swot", "SWOT", "Work"),
        NotebookTemplate("guitar-tab", "Guitar tab", "Music"),
        NotebookTemplate("court-football", "Football pitch", "Art"),
        NotebookTemplate("court-basketball", "Basketball court", "Art"),
        NotebookTemplate("court-tennis", "Tennis court", "Art"),
        NotebookTemplate("ecg", "ECG paper", "Medical"),
        NotebookTemplate("soap", "SOAP note", "Medical"),
        NotebookTemplate("history-physical", "History and physical", "Medical"),
        NotebookTemplate("drug-cards", "Drug cards", "Medical"),
        NotebookTemplate("differential", "Differential diagnosis", "Medical"),
        NotebookTemplate("anatomy-labels", "Anatomy with labels", "Medical"),
        NotebookTemplate("lab-fishbones", "Lab fishbones", "Medical"),
        NotebookTemplate("rotation-log", "Rotation log", "Medical"),
        NotebookTemplate("wireframe-phone", "Phone wireframe", "Design"),
        NotebookTemplate("wireframe-tablet", "Tablet wireframe", "Design"),
        NotebookTemplate("wireframe-desktop", "Desktop wireframe", "Design"),
        NotebookTemplate("wireframe-watch", "Watch wireframe", "Design"),
        NotebookTemplate("crazy-8s", "Crazy 8s", "Design"),
        NotebookTemplate("journey-map", "Journey map", "Design"),
        NotebookTemplate("persona", "Persona", "Design"),
        NotebookTemplate("user-flow", "User flow", "Design"),
        NotebookTemplate("usability-test", "Usability test", "Design"),
        NotebookTemplate("design-critique", "Design critique", "Design"),
        NotebookTemplate("system-design", "System design", "Code"),
        NotebookTemplate("database-tables", "Database tables", "Code"),
        NotebookTemplate("api-sheet", "API sheet", "Code"),
        NotebookTemplate("bug-report", "Bug report", "Code"),
        NotebookTemplate("standup", "Stand-up", "Code"),
        NotebookTemplate("retrospective", "Retrospective", "Code"),
        NotebookTemplate("perspective-one", "One-point perspective", "Architecture"),
        NotebookTemplate("perspective-two", "Two-point perspective", "Architecture"),
        NotebookTemplate("scale-grid", "Scale grid", "Architecture"),
        NotebookTemplate("title-block", "Title block sheet", "Architecture"),
        NotebookTemplate("elevation-sheet", "Elevation sheet", "Architecture"),
        NotebookTemplate("site-analysis", "Site analysis", "Architecture"),
        NotebookTemplate("lesson-plan", "Lesson plan", "Teaching"),
        NotebookTemplate("seating-chart", "Seating chart", "Teaching"),
        NotebookTemplate("grading-grid", "Grading grid", "Teaching"),
        NotebookTemplate("engineering-paper", "Engineering paper", "Science"),
        NotebookTemplate("log-graph", "Semi-log graph", "Science"),
        NotebookTemplate("polar-graph", "Polar graph", "Science"),
        NotebookTemplate("coordinate-plane", "Coordinate planes", "Science"),
        NotebookTemplate("chord-boxes", "Chord diagrams", "Music"),
        NotebookTemplate("drum-staff", "Drum staff", "Music"),
        NotebookTemplate("case-notes", "Case notes", "Work"),
        NotebookTemplate("client-intake", "Client intake", "Work"),
        NotebookTemplate("action-items", "Action items", "Work"),
        NotebookTemplate("custom-grid", "Custom grid", "Legacy"),
        NotebookTemplate("custom-ruled", "Custom ruled", "Legacy"),
        NotebookTemplate("custom-dots", "Custom dots", "Legacy"),
    )

    fun inCategory(category: String, recentIds: List<String> = emptyList()): List<NotebookTemplate> = when (category) {
        "All" -> all
        "Recommended" -> recommended.mapNotNull { id -> all.firstOrNull { it.id == id } }
        "Recent" -> recentIds.mapNotNull { id -> all.firstOrNull { it.id == id } }.distinctBy { it.id }
        else -> all.filter { it.category == category }
    }
}
