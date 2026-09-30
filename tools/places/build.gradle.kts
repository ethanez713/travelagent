plugins { kotlin("jvm") version "2.0.21"; application }
repositories { mavenCentral() }
dependencies { implementation("net.iakovlev:timeshape:2025b.26") }
kotlin { jvmToolchain(17) }
application { mainClass.set("GeneratePlacesKt") }
