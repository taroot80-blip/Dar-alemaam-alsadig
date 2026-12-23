# ما تستدعيه صفحة الحاسبة بالاسم من JavaScript (AndroidApp.savePdf وأخواتها)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
# أسطر الأخطاء تبقى مقروءة في Android vitals مع ملف mapping.txt
-keepattributes SourceFile,LineNumberTable,*Annotation*
-renamesourcefileattribute SourceFile
