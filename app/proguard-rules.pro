# Project-specific R8 rules.
-keep class ai.onnxruntime.** { *; }
# jaudiotagger's artwork helpers reference desktop-only java.awt / javax.imageio classes.
-dontwarn java.awt.image.BufferedImage
-dontwarn javax.imageio.ImageIO
-dontwarn javax.imageio.stream.ImageInputStream
