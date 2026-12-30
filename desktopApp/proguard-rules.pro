# sqlite-jdbc uses optional SLF4J logging, java.sql.Driver ServiceLoader, and JNI callbacks
-dontwarn org.slf4j.**
-dontnote org.sqlite.**
-keep class org.sqlite.** { *; }
