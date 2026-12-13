package dev.shampoore.app.vpn












internal fun disallowedPackages(
    self: String,
    bypass: Set<String>,
    blocked: Set<String>
): List<String> {
    val packages = mutableListOf(self)
    bypass.asSequence()
        .filter { it.isNotBlank() }
        .filterNot { it == self || it in blocked }
        .sorted()
        .forEach { packages += it }
    return packages
}
