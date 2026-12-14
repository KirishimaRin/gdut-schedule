# Keep Android widget providers, services, receivers and reflection targets
-keep class edu.gdut.schedule.**WidgetProvider { *; }
-keep class edu.gdut.schedule.WidgetListService { *; }
-keep class edu.gdut.schedule.WidgetRefreshJobService { *; }
-keep class edu.gdut.schedule.CourseReminderReceiver { *; }
-keep class edu.gdut.schedule.BootReceiver { *; }
-keep class edu.gdut.schedule.UpdateApkProvider { *; }
-keep class edu.gdut.schedule.LoginActivity { *; }
-keep class edu.gdut.schedule.MainActivity { *; }
