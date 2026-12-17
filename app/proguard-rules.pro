# Keep Shizuku API and bound UserService AIDL classes when R8 minify is enabled
-keep class rikka.shizuku.** { *; }
-keep class com.stretchbox.app.shell.ShizukuUserService { *; }
-keep interface com.stretchbox.app.IUserService { *; }
-keep class com.stretchbox.app.IUserService$* { *; }
