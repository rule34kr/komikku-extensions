import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Teldrive"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        name = "Teldrive"
        lang = "all"
        baseUrl {
            custom("https://example.com/api")
        }
    }
}

dependencies {
    implementation("com.github.gpanther:java-nat-sort:natural-comparator-1.1")
}