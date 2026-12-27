import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    factoryClass = "eu.kanade.tachiyomi.extension.all.teldrive.TeldriveFactory"
    name = "Teldrive"
    versionCode = 20
    contentWarning = ContentWarning.SAFE

    source {
        name = "Teldrive (1)"
        lang = "all"
        id = 5819495366209846687L
        baseUrl = "https://example.com/api"
    }
    source {
        name = "Teldrive (2)"
        lang = "all"
        id = 5748254415763359382L
        baseUrl = "https://example.com/api"
    }
    source {
        name = "Teldrive (3)"
        lang = "all"
        id = 5047828311580099984L
        baseUrl = "https://example.com/api"
    }
    source {
        name = "Teldrive (4)"
        lang = "all"
        id = 7426690357675189201L
        baseUrl = "https://example.com/api"
    }
    source {
        name = "Teldrive (5)"
        lang = "all"
        id = 8403475926545195074L
        baseUrl = "https://example.com/api"
    }
    source {
        name = "Teldrive (6)"
        lang = "all"
        id = 741281696112899937L
        baseUrl = "https://example.com/api"
    }
    source {
        name = "Teldrive (7)"
        lang = "all"
        id = 375734556146472187L
        baseUrl = "https://example.com/api"
    }
    source {
        name = "Teldrive (8)"
        lang = "all"
        id = 7730217944579696978L
        baseUrl = "https://example.com/api"
    }
    source {
        name = "Teldrive (9)"
        lang = "all"
        id = 8704608051171024206L
        baseUrl = "https://example.com/api"
    }
    source {
        name = "Teldrive (10)"
        lang = "all"
        id = 5727409459880724166L
        baseUrl = "https://example.com/api"
    }
}

dependencies {
    implementation("com.github.gpanther:java-nat-sort:natural-comparator-1.1")
}
