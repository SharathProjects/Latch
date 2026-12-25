-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
# Logging could leak what the app handles, so release builds have none.
-assumenosideeffects class android.util.Log { public static int v(...); public static int d(...); public static int i(...); }
