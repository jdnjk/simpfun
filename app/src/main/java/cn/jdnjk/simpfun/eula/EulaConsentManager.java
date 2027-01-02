package cn.jdnjk.simpfun.eula;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import java.util.Map;

/**
 * 协议同意状态与第三方 SDK 授权开关的持久化。
 */
public final class EulaConsentManager {

    private static final String PREFS_NAME = "eula_consent";
    private static final String KEY_ACCEPTED = "accepted";

    private EulaConsentManager() {
    }

    private static SharedPreferences prefs(@NonNull Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    /** 用户是否已完成协议同意流程（含必选协议同意与 SDK 选择）。 */
    public static boolean hasAccepted(@NonNull Context context) {
        return prefs(context).getBoolean(KEY_ACCEPTED, false);
    }

    public static boolean isDocumentAgreed(@NonNull Context context, @NonNull EulaDocument document) {
        return prefs(context).getBoolean(document.getPrefKey(), false);
    }

    /** 第三方 SDK 是否启用；未设置过时默认启用，以兼容旧版本行为。 */
    public static boolean isSdkEnabled(@NonNull Context context, @NonNull ThirdPartySdk sdk) {
        return prefs(context).getBoolean(sdk.getPrefKey(), true);
    }

    /** 保存本次同意结果：文档同意项与 SDK 启用状态。 */
    public static void saveConsent(@NonNull Context context,
                                   @NonNull Map<EulaDocument, Boolean> documents,
                                   @NonNull Map<ThirdPartySdk, Boolean> sdks) {
        SharedPreferences.Editor editor = prefs(context).edit();
        for (EulaDocument doc : EulaDocument.values()) {
            editor.putBoolean(doc.getPrefKey(), Boolean.TRUE.equals(documents.get(doc)));
        }
        for (ThirdPartySdk sdk : ThirdPartySdk.values()) {
            Boolean enabled = sdks.get(sdk);
            editor.putBoolean(sdk.getPrefKey(), enabled == null || enabled);
        }
        editor.putBoolean(KEY_ACCEPTED, true);
        editor.apply();
    }
}
