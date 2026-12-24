# Keep application entry points referenced from AndroidManifest.xml
-keep class com.example.MainActivity { *; }
-keep class com.example.service.FloatingMediaService { *; }
-keep class com.example.service.MediaNotificationListenerService { *; }
-keep class com.example.service.ExitReceiver { *; }
