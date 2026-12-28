# Project-specific R8 rules. Add keep rules here when a library or reflection needs them.
# Libraries bring their own rules; SQLCipher's instructions ask the app for these.

# Only unused code goes. Names stay, so an error report can be read, and nothing here needs hiding:
# the source is public.
-dontobfuscate

# SQLCipher's native code finds these classes and their members by name.
-keep,includedescriptorclasses class net.zetetic.database.** { *; }
-keep,includedescriptorclasses interface net.zetetic.database.** { *; }
