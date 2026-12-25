# The document scanner's library makes this class by its name. Its own rule keeps the class but not the constructor, which R8 then takes out,
# and the scanner fails before it reaches Google's services.
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
