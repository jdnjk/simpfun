package cn.jdnjk.simpfun.mcp;

import java.util.HashMap;
import java.util.Map;

/**
 * 工具分类，仅用于 App 内的工具管理页面分组。
 *
 * <p>新增工具若前缀不在已知规则内，会落到「其他」，不会因为漏写而消失。
 */
public final class McpToolCatalog {

    public static final String C_ACCOUNT = "账号与服务器";
    public static final String C_FILE = "文件";
    public static final String C_TASK = "任务与计划";
    public static final String C_TERMINAL = "终端";
    public static final String C_QUICK = "快捷指令";
    public static final String C_OTHER = "其他";

    public static final String[] CATEGORY_ORDER = {
            C_ACCOUNT, C_FILE, C_TASK, C_TERMINAL, C_QUICK, C_OTHER
    };

    private static final Map<String, String> EXPLICIT = new HashMap<>();

    static {
        put(C_ACCOUNT, "user_info", "server_list", "server_detail", "server_start", "server_stop",
                "server_restart", "server_kill", "server_specs", "server_create");
        put(C_TASK, "tasks_list", "plan_list", "plan_create", "plan_delete");
        put(C_TERMINAL, "terminal_get_logs", "terminal_send_command");
        put(C_QUICK, "quick_command_list", "quick_command_create",
                "quick_command_update", "quick_command_delete");
    }

    private McpToolCatalog() {
    }

    private static void put(String category, String... names) {
        for (String name : names) {
            EXPLICIT.put(name, category);
        }
    }

    public static String categoryOf(String toolName) {
        if (toolName == null || toolName.isEmpty()) {
            return C_OTHER;
        }
        String category = EXPLICIT.get(toolName);
        if (category != null) {
            return category;
        }
        if (toolName.startsWith("file_")) {
            return C_FILE;
        }
        return C_OTHER;
    }
}
