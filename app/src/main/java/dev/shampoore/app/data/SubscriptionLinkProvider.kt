package dev.shampoore.app.data

import mobile.Mobile

internal fun interface SubscriptionLinkProvider {
    @Throws(Exception::class)
    fun links(subscription: String): List<String>
}

internal object NativeSubscriptionLinkProvider : SubscriptionLinkProvider {
    override fun links(subscription: String): List<String> =
        Mobile.configLinks(subscription)
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
}
