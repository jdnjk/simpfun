package cn.jdnjk.simpfun.ui.setting;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

public class AppIconManager {

    public static final int ICON_DEFAULT = 0;
    public static final int ICON_HXC = 1;

    private static final String KEY_APP_ICON = "app_icon";
    private static final String ALIAS_DEFAULT = "cn.jdnjk.simpfun.SplashActivityDefault";
    private static final String ALIAS_HXC = "cn.jdnjk.simpfun.SplashActivityHxc";

    private final Context appContext;
    private final SettingsSaveManager saveManager;

    public AppIconManager(Context context) {
        appContext = context.getApplicationContext();
        saveManager = SettingsSaveManager.getInstance(appContext);
    }

    /** 当前选中的图标，默认新春图标 */
    public int getIcon() {
        return saveManager.getInt(KEY_APP_ICON, ICON_HXC);
    }

    /** 保存选择并立即切换桌面图标 */
    public void setIcon(int icon) {
        if (icon != ICON_DEFAULT && icon != ICON_HXC) {
            icon = ICON_HXC;
        }
        saveManager.putInt(KEY_APP_ICON, icon);
        saveManager.flush();
        applyIcon(icon);
    }

    /** 仅同步系统组件状态，不修改偏好 */
    public void applyIcon(int icon) {
        PackageManager pm = appContext.getPackageManager();
        String pkg = appContext.getPackageName();
        ComponentName defaultAlias = new ComponentName(pkg, ALIAS_DEFAULT);
        ComponentName hxcAlias = new ComponentName(pkg, ALIAS_HXC);
        // 先启用目标别名再停用另一个，避免桌面出现短暂的无图标状态
        ComponentName toEnable = icon == ICON_HXC ? hxcAlias : defaultAlias;
        ComponentName toDisable = icon == ICON_HXC ? defaultAlias : hxcAlias;
        pm.setComponentEnabledSetting(toEnable,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP);
        pm.setComponentEnabledSetting(toDisable,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP);
    }
}
