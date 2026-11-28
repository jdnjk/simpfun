package cn.jdnjk.simpfun.mcp;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 需要用户二次确认的 MCP 工具集合。
 *
 * <p>用普通 SharedPreferences 存：设置页与 MCP 服务、通知广播都在同一进程，
 * 写入后可立即读到，不走 SettingsSaveManager 的防抖队列。
 */
public final class McpApprovalStore {

    private static final String PREFS = "mcp_approval";
    private static final String KEY_CONFIRM_TOOLS = "confirm_tools";
    private static final String KEY_DISABLED_TOOLS = "disabled_tools";

    /** 默认需要确认：删除类，以及新建实例、上传文件这类不可逆或产生费用的操作。 */
    private static final Set<String> DEFAULT_CONFIRM = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(
                    "file_delete",
                    "plan_delete",
                    "quick_command_delete",
                    "server_create",
                    "file_upload"
            )));

    private McpApprovalStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isRequired(Context context, String toolName) {
        if (toolName == null || toolName.isEmpty()) {
            return false;
        }
        return getRequiredTools(context).contains(toolName);
    }

    public static void setRequired(Context context, String toolName, boolean required) {
        if (toolName == null || toolName.isEmpty()) {
            return;
        }
        Set<String> current = getRequiredTools(context);
        boolean changed = required ? current.add(toolName) : current.remove(toolName);
        if (changed) {
            prefs(context).edit().putStringSet(KEY_CONFIRM_TOOLS, current).apply();
        }
    }

    public static Set<String> getRequiredTools(Context context) {
        // getStringSet 返回的集合不允许直接改，统一拷贝一份。
        return new HashSet<>(prefs(context).getStringSet(KEY_CONFIRM_TOOLS, DEFAULT_CONFIRM));
    }

    public static void resetToDefault(Context context) {
        prefs(context).edit().remove(KEY_CONFIRM_TOOLS).apply();
    }

    /** 工具是否对 AI 暴露（默认全部启用，只记录被禁用的）。 */
    public static boolean isToolEnabled(Context context, String toolName) {
        if (toolName == null || toolName.isEmpty()) {
            return true;
        }
        return !getDisabledTools(context).contains(toolName);
    }

    public static void setToolEnabled(Context context, String toolName, boolean enabled) {
        if (toolName == null || toolName.isEmpty()) {
            return;
        }
        Set<String> current = getDisabledTools(context);
        boolean changed = enabled ? current.remove(toolName) : current.add(toolName);
        if (changed) {
            prefs(context).edit().putStringSet(KEY_DISABLED_TOOLS, current).apply();
        }
    }

    public static Set<String> getDisabledTools(Context context) {
        return new HashSet<>(prefs(context).getStringSet(KEY_DISABLED_TOOLS, Collections.emptySet()));
    }
}
