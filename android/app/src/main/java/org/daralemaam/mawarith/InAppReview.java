package org.daralemaam.mawarith;

import android.app.Activity;
import android.content.SharedPreferences;
import com.google.android.play.core.review.ReviewInfo;
import com.google.android.play.core.review.ReviewManager;
import com.google.android.play.core.review.ReviewManagerFactory;

/**
 * نافذة تقييم Google Play المدمجة، بسطر واحد عند لحظة نجاح فعلية: InAppReview.onSuccess(activity)
 * - لا تُعرض عند الفتح الأول أبدًا: تُطلب بعد ثالث قسمة ناجحة، وبعد يومين على الأقل من أول تشغيل.
 * - لا تُكرَّر قبل 90 يومًا، وGoogle نفسها تحدّ عدد مرات ظهورها.
 * - النافذة نافذة النظام كما هي: لا نص منا يوحي بعدد النجوم، ولا سؤال «هل أعجبك التطبيق؟» قبلها.
 * - من عنده مشكلة فطريقه «المسائل والمراسلة» وبريد التواصل في الحاسبة، وهما ظاهران دائمًا.
 * لا تعمل إلا في نسخة مثبّتة من Google Play؛ وفي غيرها تُتجاهل بصمت.
 */
final class InAppReview {
    private static final String PREFS = "in_app_review";
    private static final int MIN_SUCCESSES = 3;
    private static final long MIN_AGE_MS = 2L * 24 * 60 * 60 * 1000;
    private static final long REPEAT_MS = 90L * 24 * 60 * 60 * 1000;

    private InAppReview() {}

    /** يُستدعى مرة واحدة عند بدء التطبيق ليُسجَّل تاريخ أول تشغيل. */
    static void markFirstRun(Activity a) {
        SharedPreferences p = a.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
        if (p.getLong("first", 0) == 0) p.edit().putLong("first", System.currentTimeMillis()).apply();
    }

    /**
     * يُستدعى بعد كل قسمة ناجحة. يُرجع true إن طُلبت نافذة التقييم الآن،
     * ليمتنع التطبيق عن عرض إعلان فوقها.
     */
    static boolean onSuccess(Activity a) {
        SharedPreferences p = a.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long first = p.getLong("first", 0);
        if (first == 0) { first = now; p.edit().putLong("first", now).apply(); }
        int n = p.getInt("successes", 0) + 1;
        p.edit().putInt("successes", n).apply();

        if (n < MIN_SUCCESSES) return false;
        if (now - first < MIN_AGE_MS) return false;
        long asked = p.getLong("asked", 0);
        if (asked != 0 && now - asked < REPEAT_MS) return false;

        p.edit().putLong("asked", now).apply();
        try {
            ReviewManager manager = ReviewManagerFactory.create(a);
            manager.requestReviewFlow().addOnCompleteListener(task -> {
                if (!task.isSuccessful() || a.isFinishing() || a.isDestroyed()) return;
                ReviewInfo info = task.getResult();
                manager.launchReviewFlow(a, info);
            });
        } catch (Throwable ignored) {
            return false;
        }
        return true;
    }
}
