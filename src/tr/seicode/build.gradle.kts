import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

yuzono {
    name = "Seicode"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    libVersion = "16"

    source {
        lang = "tr"
        baseUrl = "https://seicode.net"
    }

    deeplink {
        path("/..*")
    }
}
