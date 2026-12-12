package com.sourcemusic.app.config

import com.sourcemusic.app.BuildConfig

data class AppConfig(
    val authBaseUrl: String,
    val apiBaseUrl: String,
    val consumerKey: String,
    val shopId: String,
    val redirectUri: String,
    val sentryDsn: String,
) {
    /** Blank consumer key => Sandbox Preview provider. */
    val useSandboxPreview: Boolean get() = consumerKey.isBlank()
    val authorizeEndpoint: String get() = authBaseUrl.trimEnd('/') + "/oauth2/authorize"
    val tokenEndpoint: String get() = authBaseUrl.trimEnd('/') + "/oauth2/token"

    companion object {
        fun fromBuildConfig() = AppConfig(
            authBaseUrl = BuildConfig.SEVEN_DIGITAL_AUTH_URL,
            apiBaseUrl = BuildConfig.SEVEN_DIGITAL_API_URL,
            consumerKey = BuildConfig.SEVEN_DIGITAL_CONSUMER_KEY,
            shopId = BuildConfig.SEVEN_DIGITAL_SHOP_ID,
            redirectUri = BuildConfig.SEVEN_DIGITAL_REDIRECT_URI,
            sentryDsn = BuildConfig.SENTRY_DSN,
        )
    }
}
