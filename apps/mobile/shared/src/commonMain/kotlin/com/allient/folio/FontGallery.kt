package com.allient.folio

/** The free fonts **Add font** offers from Google Fonts, the same on both platforms. */
object FontGallery {
    enum class Style { Cursive, Print, Notes, Marker, Hindi, Chinese }

    class Entry(val name: String, val style: Style) {
        /** The file, without its extension, of the picture of the name written in the font: the gallery shows it without a connection. */
        val sample = name.replace(" ", "")
    }

    /** Handwritten faces that Folio does not bundle. */
    val fonts: List<Entry> = listOf(
        Style.Cursive to "Parisienne,Allura,Alex Brush,Satisfy,Cookie,Kaushan Script,Yellowtail,Tangerine,Italianno,Marck Script," +
            "Pinyon Script,Corinthia,Playball,Mrs Saint Delafield,Mr Dafoe,Damion,Petit Formal Script,Style Script,Niconne,Norican," +
            "Arizonia,Herr Von Muellerhoff,Qwigley,MonteCarlo,Rouge Script,Rochester,Euphoria Script,Mr De Haviland,Montez,Imperial Script," +
            "WindSong,Clicker Script,Ephesis",
        Style.Print to "Short Stack,Mali,Itim,Sriracha,Comic Neue,Coming Soon,Schoolbell,Gaegu,Amatic SC,Sue Ellen Francisco," +
            "Pangolin,Shantell Sans,Playpen Sans,Klee One,Fuzzy Bubbles,Grandstander,Hi Melody,Patrick Hand SC,Delius Swash Caps,Chilanka," +
            "Crafty Girls,Walter Turncoat,Unkempt,Gamja Flower,Borel",
        Style.Notes to "Homemade Apple,Reenie Beanie,La Belle Aurore,Zeyada,Over the Rainbow,Just Another Hand,Gloria Hallelujah,Nanum Pen Script,Bad Script," +
            "Annie Use Your Telescope,Kristi,Dawning of a New Day,Calligraffitti,Give You Glory,Waiting for the Sunrise," +
            "Just Me Again Down Here,Loved by the King,The Girl Next Door,Shadows Into Light Two,Beth Ellen,Mansalva,Delicious Handrawn," +
            "Swanky and Moo Moo,Grape Nuts,Sedgwick Ave,Square Peg",
        Style.Marker to "Permanent Marker,Rock Salt,Caveat Brush,Lobster,Knewave,Cabin Sketch," +
            "Nanum Brush Script,Leckerli One,Grand Hotel,Love Ya Like A Sister",
        Style.Hindi to "Amita,Tillana",
        Style.Chinese to "Ma Shan Zheng,Long Cang,Zhi Mang Xing,Liu Jian Mao Cao",
    ).flatMap { (style, names) -> names.split(',').map { Entry(it, style) } }

    /** A family name as typed, made safe for the query: letters, digits and single spaces. */
    fun cleanName(typed: String): String = typed.replace(Regex("[^\\p{L}\\p{N} ]+"), " ").replace(Regex(" +"), " ").trim().take(60)
}

/** The names of font files inside a downloaded ZIP. */
object FontFiles {
    /** Google names a family's widths and sizes "Roboto_Condensed-Regular.ttf": they count as Roboto. */
    fun familyKey(file: String) = familyName(file).let { if ('-' in file) it.substringBefore('_') else it }

    /** "PlayfairDisplay-Regular.ttf" and "Caveat-VariableFont_wght.ttf" are named by what comes before the style. */
    fun familyName(file: String) = file.substringBeforeLast('.').substringBefore('-').replace(Regex("_\\d+pt.*"), "")
        .replace(Regex("(?<=\\p{Ll})(?=\\p{Lu})"), " ")

    /** Regular first, then the variable font (which opens at its regular weight), then anything upright. */
    fun styleRank(file: String): Int = when {
        file.contains("Italic", ignoreCase = true) -> 3
        file.contains("-Regular", ignoreCase = true) -> 0
        file.contains("VariableFont", ignoreCase = true) || '-' !in file -> 1
        else -> 2
    }

    /** Orders the files of one family so the regular style comes first. */
    val regularFirst: Comparator<String> = compareBy({ styleRank(it) }, { it.length })
}
