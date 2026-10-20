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

# The whole engine is kept: the game reaches nearly all of it, and keeping it makes ProGuard check
# every reference it makes (the runtime-gap lint). Slipstream, the Slick decoders and jorbis are
# shrunk to what the engine reaches (Slipstream's mod-manager UI/validation code is not needed).
-keep class xyz.znix.** { *; }

# The kXML2 pull parser and the XmlPull API are used only by the jdk-extras bridge (a library jar
# for ProGuard), so nothing in the program classes references them: keep them explicitly.
-keep class org.kxml2.io.KXmlParser { *; }
-keep class org.xmlpull.v1.** { *; }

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
# invokedynamic bootstraps of Java lambdas: implemented by the Clearwing transpiler, not the runtime.
-dontwarn java.lang.invoke.**
# JDOM2's JAXP/XSD/StAX classes reference javax.xml.*; nothing reachable uses them.
-dontwarn org.jdom2.**
