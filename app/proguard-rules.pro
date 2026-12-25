# Keep Kotlin coroutines metadata & metadata classes
-keepclassmembers class kotlinx.coroutines.** { *; }

# Keep ktmidi classes accessed reflectively if any
-keep class dev.atsushieno.ktmidi.** { *; }

# Android MIDI & Bluetooth callbacks
-keepclassmembers class * extends android.media.midi.MidiManager$DeviceCallback { *; }
-keepclassmembers class * extends android.bluetooth.le.ScanCallback { *; }

# Keep line numbers for readable crash traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
