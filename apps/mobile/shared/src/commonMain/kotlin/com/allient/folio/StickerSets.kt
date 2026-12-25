package com.allient.folio

/** The emoji of the sticker picker, one string per category; each host splits them and hides what its font cannot draw. */
object StickerSets {
    /** A category: the emoji on its button and its stickers. [field] is the [Professions] id it belongs to, or empty. */
    class Set(val field: String, val icon: String, val emoji: String)

    val general: List<Set> = listOf(
        Set("", "😀", "😀😃😄😁😆😅😂🤣😊😇🙂😉😍🥰😘😋😎🤓🤔😴🥳😭😡🤯😱🤗🙄😬🤩"),
        Set("", "🐶", "🐶🐱🐭🐹🐰🦊🐻🐼🐨🐯🦁🐮🐷🐸🐵🐔🐧🐦🦉🦄🐝🦋🐢🐙🐬🐳🦒🐾"),
        Set("", "🍎", "🍎🍊🍋🍌🍉🍇🍓🍒🥑🍕🍔🍟🌮🍣🍦🍩🍪🎂☕🍵🥤🍷"),
        Set("", "📚", "📚📖✏️🖊️📝📎📌✂️📏🧮💡🔬🔭🧪🎒🎓🏆🥇⏰📅💻📱🎧🎨🎸🎯"),
        Set("", "⭐", "⭐🌟✨💫🔥💥💯✅❌❗❓💬💭🚀🌈☀️🌙⚡❄️🌸🌻🍀❤️🧡💛💚💙💜🖤👍👏🙌"),
    )

    /** Shown with the anatomy diagrams, which follow it. */
    val medical = Set("medical", "🩺", "🩺💊💉🩸🧬🦠🫀🫁🧠🦷🦴👁️👂👃🩻🩹🩼🧫🧪🔬🌡️⚕️🏥🚑😷🤒🤕🤧🥼🧴⏱️📋")

    val fields: List<Set> = listOf(
        Set("design", "🎨", "🎨🖌️🖍️✏️📐📏🧩🖼️🔍💡🧠🎯📱💻🖥️⌨️🖱️✂️📌🧵🔲🔳🔶🔷🌈👁️🗂️✨🪄"),
        Set("software", "💻", "💻🖥️⌨️🖱️🐛🐞⚙️🔧🔨🔒🔓🔑☁️🌐📡🔌🔋💾📀📁📂🗄️📊📈📉🧪🚀🛠️✅❌⚠️🔥"),
        Set("architecture", "🏗️", "🏗️🏛️🏠🏡🏢🏬🏭🏘️🏚️🧱🪟🚪📐📏🪜🛠️🔨🧰🚧🌳🌲🪴🛋️🛏️🚿🛁🚽🔑🗺️🧭"),
        Set("engineering", "⚙️", "⚙️🔧🔩🛠️🔨🧰🔌🔋💡🔦⚡🧲🧮📐📏🏗️🚧🛢️🏭🚂✈️🚗🚀🛰️🔭🌡️📡🔬💻🧪"),
        Set("science", "🔭", "🔭🔬🧪🧫🧬🦠⚗️🧲⚛️🌍🌎🌌🪐🌙☀️⭐☄️🌡️💧🔥⚡🧮📐📏🌱🍃🦴🐜🐛🧊"),
        Set("teaching", "🍎", "🍎📚📖✏️🖍️📝📋✅❌⭐🏆🥇🎓🎒🧮🔢🔤🗣️💬🔔⏰📅🖼️🎨🎵🏫🙋👏💯"),
        Set("business", "⚖️", "⚖️💼📈📉📊💰💵💳🏦🤝📝📄📑🗂️📁📌📎🖋️🔒🔑📞📧🗓️⏰🎯🏢📣💡✅❌⚠️"),
        Set("music", "🎵", "🎵🎶🎼🎹🎸🎻🎺🎷🥁🪕🪗🎤🎧📻🔔🎙️🎚️🎛️🎬🎭💃🕺🪘📯🔊🔉🔈🔇"),
    )

    /** The field sets with the medical one, the person's own first. */
    fun fieldsFor(profession: String): List<Set> {
        val own = fields.firstOrNull { it.field == profession } ?: return listOf(medical) + fields
        return listOf(own, medical) + fields.filter { it !== own }
    }
}
