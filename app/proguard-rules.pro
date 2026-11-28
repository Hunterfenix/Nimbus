# Regole R8 specifiche dell'app.
# Compose, Koin, Ktor e kotlinx.serialization includono già le loro regole "consumer".
# Le classi @Serializable dei DTO verranno gestite dalle regole incluse in kotlinx.serialization.

# Stack trace leggibili nei report di crash inviati manualmente (nessun crash reporter automatico).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
