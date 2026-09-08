# R8 shrinks and renames the release build. Most libraries here ship their own
# rules, so this file only covers what R8 cannot work out by reading the code.

# SQLCipher calls back into these classes from its native library. R8 cannot see
# those calls, so without this the encrypted database fails to open in release
# builds only, which is the worst way to find out.
-keep class net.zetetic.database.** { *; }
-keepclassmembers class net.zetetic.database.** { *; }

# Room looks up the generated PaisaDb_Impl class by name at runtime.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }

# The entities are the shape of the stored rows. Keeping them keeps the column
# names in the generated SQL matching the fields they read back into.
-keep class dev.piyush.paisa.data.** { *; }

# Line numbers make a crash report from a user readable. The source file name
# itself is hidden, since it says nothing useful once the classes are renamed.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
