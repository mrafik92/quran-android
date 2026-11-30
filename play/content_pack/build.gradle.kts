plugins {
    id("com.android.asset-pack")
}

// The large optional assets, delivered with the install on Google Play. See "Google Play bundle" in AGENTS.md.
assetPack {
    packName.set("content_pack")
    dynamicDelivery { deliveryType.set("install-time") }
}

// The plugin reads a pack's files from src/main/assets only, so the page fonts and the recognition models are
// copied there from the app's ignored local asset directories. The app keeps the small files beside them.
val stageAssets by tasks.registering(Sync::class) {
    from(rootProject.layout.projectDirectory.dir("app/src/main/assets")) {
        include("madani-local/**/*.ttf", "recitation-local/*.bin")
    }
    into(layout.projectDirectory.dir("src/main/assets"))
}
