package com.drdisagree.teledrive.domain.model

enum class AppTheme(val label: String, val description: String) {
    LIGHT("Arctic White", "Clean white and blue"),
    DARK("Midnight Slate", "Deep slate and cool blue"),
    SYSTEM("System", "Follow your device"),
    CRIMSON("Crimson AMOLED", "Pure black, red and white"),
    OCEAN("Ocean Blue", "Navy and cyan"),
    EMERALD("Emerald Green", "Forest and mint"),
    VIOLET("Royal Violet", "Deep purple"),
    GOLD("Golden Premium", "Black and amber"),
    ROSE("Rose Pink", "Deep rose and pink")
}

enum class HomeEmblem(val label: String) {
    CRIMSON("Crimson Shield"),
    BLUE("Blue Glass"),
    WHITE("Minimal White"),
    EMERALD("Emerald Geo"),
    VIOLET("Violet Orbit"),
    GOLD("Gold Premium")
}
