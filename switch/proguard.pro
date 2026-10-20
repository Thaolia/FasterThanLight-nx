# Shrink-only pass before the Clearwing transpile. Clearwing keeps every method of a class it
# needs, so unused kotlin-stdlib / library methods that call JDK APIs missing from the Clearwing
# runtime would otherwise fail the transpile. The Clearwing runtime is the -libraryjars, so
# every "can't find referenced class/method" warning is a JDK API the runtime lacks.
-dontoptimize
-dontobfuscate
-dontpreverify
-verbose
-dontnote **

# Clearwing reads line numbers / source files for stack traces.
-keepattributes LineNumberTable,SourceFile,Signature,InnerClasses,EnclosingMethod,*Annotation*

# jdk-extras (overrides/additions to the runtime) is passed as a library jar ahead of the runtime,
# so it is never shrunk and library classes may depend on it.

# Entry point and everything implemented natively in C++.
-keep class com.pocketwormhole.nx.SwitchLauncher {
    public static void main(java.lang.String[]);
}
-keepclasseswithmembers class * {
    native <methods>;
}

# Enum reflection (values()/valueOf) is used by the engine's XML deserialisers.
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# kotlin-stdlib references JDK APIs the Clearwing runtime does not ship (java.util.stream,
# java.nio.file.Files, java.time ...); unreachable code is dropped, reachable code shows up as a
# "Method not resolved" transpile error instead.
-dontwarn kotlin.**
