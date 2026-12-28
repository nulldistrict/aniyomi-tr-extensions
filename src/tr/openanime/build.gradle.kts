import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

yuzono {
    name = "OpenAnime"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    libVersion = "16"

    source {
        lang = "tr"
        baseUrl = "https://openani.me"
    }

    deeplink {
        path("/..*")
    }
}
