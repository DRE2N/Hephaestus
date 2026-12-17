rootProject.name = "Hephaestus"
if (file("../Rhea/settings.gradle.kts").isFile) {
    includeBuild("../Rhea")
}
