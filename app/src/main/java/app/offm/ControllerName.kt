package app.offm

// An unidentified sender must never inherit the app or system package name.
internal fun controllerName(name: String?): String =
    name?.takeIf { it.isNotEmpty() } ?: "offm.unknown_controller"
