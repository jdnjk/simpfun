package cn.jdnjk.simpfun.mcp;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import cn.jdnjk.simpfun.ui.ins.files.FileSearchEngine;

import cn.jdnjk.simpfun.api.UserApi;
import cn.jdnjk.simpfun.api.ins.CServerApi;
import cn.jdnjk.simpfun.api.ins.FileApi;
import cn.jdnjk.simpfun.api.ins.MainApi;
import cn.jdnjk.simpfun.api.ins.PlanAPI;
import cn.jdnjk.simpfun.api.ins.PowerApi;
import cn.jdnjk.simpfun.api.ins.TasksApi;
import cn.jdnjk.simpfun.api.ins.file.FileCallback;
import cn.jdnjk.simpfun.api.ins.file.FileTransferApi;
import cn.jdnjk.simpfun.model.QuickCommandNode;
import cn.jdnjk.simpfun.service.TerminalWebSocketManager;
import cn.jdnjk.simpfun.ui.setting.QuickCommandStorage;
import okhttp3.Call;
import okhttp3.Response;

/**
 * 内置 MCP 工具集合。
 */
public class McpBuiltinTools {

    /** 行级读写要整体载入内存，超过这个字符数直接拒绝，避免 OOM 与写坏大文件。 */
    private static final int MAX_TEXT_EDIT_CHARS = 2 * 1024 * 1024;

    public static McpToolRegistry createRegistry(Context appContext) {
        Context ctx = appContext.getApplicationContext();
        List<McpTool> tools = Arrays.asList(
                new UserInfoTool(ctx),
                new ServerListTool(ctx),
                new ServerDetailTool(ctx),
                new ServerPowerTool(ctx, "server_start", PowerApi.Action.START, "启动简幻欢服务器"),
                new ServerPowerTool(ctx, "server_stop", PowerApi.Action.STOP, "停止简幻欢服务器"),
                new ServerPowerTool(ctx, "server_restart", PowerApi.Action.RESTART, "重启简幻欢服务器"),
                new ServerPowerTool(ctx, "server_kill", PowerApi.Action.KILL, "强制结束简幻欢服务器"),
                new ServerSpecsTool(ctx),
                new ServerCreateTool(ctx),
                new TasksListTool(ctx),
                new FileListTool(ctx),
                new FileSearchTool(ctx),
                new FileReadTool(ctx),
                new FileReadLinesTool(ctx),
                new FileWriteTool(ctx),
                new FileReplaceLinesTool(ctx),
                new FileDeleteTool(ctx),
                new FileMoveTool(ctx),
                new FileCopyTool(ctx),
                new FileRenameTool(ctx),
                new FileFixPermissionsTool(ctx),
                new FileCreateTool(ctx),
                new FileUnzipTool(ctx),
                new FileDownloadTool(ctx),
                new FileUploadTool(ctx),
                new PlanListTool(ctx),
                new PlanCreateTool(ctx),
                new PlanDeleteTool(ctx),
                new TerminalGetLogsTool(ctx),
                new TerminalSendCommandTool(ctx),
                new QuickCommandListTool(ctx),
                new QuickCommandCreateTool(ctx),
                new QuickCommandUpdateTool(ctx),
                new QuickCommandDeleteTool(ctx)
        );
        return new McpToolRegistry(tools);
    }

    // ---------- Base helpers ----------
    private abstract static class BaseTool implements McpTool {
        protected final Context appContext;
        protected final BlockingApiBridge bridge;

        BaseTool(Context appContext) {
            this.appContext = appContext.getApplicationContext();
            this.bridge = new BlockingApiBridge(appContext);
        }

        protected String requireToken() throws McpToolException {
            String token = BlockingApiBridge.simpfunToken(appContext);
            if (token == null || token.isEmpty()) {
                throw new McpToolException("请先登录简幻欢账号");
            }
            return token;
        }

        protected int requireServerId(JSONObject args) throws McpToolException {
            if (!args.has("server_id")) {
                throw new McpToolException("缺少必需参数: server_id");
            }
            return args.optInt("server_id");
        }

        protected JSONObject emptySchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                schema.put("properties", new JSONObject());
            } catch (Exception ignored) {}
            return schema;
        }


        protected JSONObject singleIntSchema(String paramName, String description) {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject p = new JSONObject();
                p.put("type", "integer");
                p.put("description", description);
                props.put(paramName, p);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put(paramName));
            } catch (Exception ignored) {}
            return schema;
        }

        protected JSONObject stringOrObjectResult(String text) {
            JSONObject r = new JSONObject();
            try {
                r.put("text", text);
            } catch (Exception ignored) {}
            return r;
        }

        /**
         * 按 (名称, 类型, 说明) 三元组拼 properties，减少多参数 schema 的样板代码。
         */
        protected JSONObject schema(JSONArray required, String... triples) {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                for (int i = 0; i + 2 < triples.length; i += 3) {
                    JSONObject p = new JSONObject();
                    p.put("type", triples[i + 1]);
                    p.put("description", triples[i + 2]);
                    props.put(triples[i], p);
                }
                schema.put("properties", props);
                schema.put("required", required == null ? new JSONArray() : required);
            } catch (Exception ignored) {}
            return schema;
        }

        /** 把 CServerApi 这类返回 okhttp3.Call 的接口同步成 JSONObject（要求 code == 200）。 */
        protected JSONObject awaitCall(Call call) throws McpToolException {
            return bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    call.enqueue(new okhttp3.Callback() {
                        @Override
                        public void onFailure(okhttp3.Call c, java.io.IOException e) {
                            fail.accept("网络失败: " + e.getMessage());
                        }

                        @Override
                        public void onResponse(okhttp3.Call c, Response response) {
                            try (Response r = response) {
                                String body = r.body() == null ? "" : r.body().string();
                                JSONObject json = new JSONObject(body);
                                if (json.optInt("code") == 200) {
                                    ok.accept(json);
                                } else {
                                    fail.accept(json.optString("msg", "HTTP " + r.code()));
                                }
                            } catch (Exception e) {
                                fail.accept("解析失败: " + e.getMessage());
                            }
                        }
                    }));
        }
        /** 读取远端文本文件，返回内容（空字符串代表成功但内容为空）。 */
        protected String readRemoteFile(int serverId, String path) throws McpToolException {
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new FileApi().fetchFileContent(appContext, serverId, path, new FileCallback() {
                        @Override public void onSuccess(JSONObject d) { ok.accept(d); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            return data.optString("content", "");
        }

        /** 覆盖写入远端文本文件。 */
        protected JSONObject writeRemoteFile(int serverId, String path, String content) throws McpToolException {
            return bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new FileApi().saveFileContent(appContext, serverId, path, content, new FileCallback() {
                        @Override public void onSuccess(JSONObject d) { ok.accept(d); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
        }
    }

    // ---------- user_info ----------
    private static class UserInfoTool extends BaseTool {
        UserInfoTool(Context context) { super(context); }
        @Override public String getName() { return "user_info"; }
        @Override public String getDescription() { return "获取当前登录简幻欢账号的个人信息（用户名、UID、积分、钻石、QQ、认证状态、Pro 状态、创建时间、公告等）"; }
        @Override public JSONObject getInputSchema() { return emptySchema(); }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            String token = requireToken();
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new UserApi(appContext).getUserInfo(token, new UserApi.InstanceCallback() {
                        @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            JSONObject info = data.optJSONObject("info");
            if (info != null) {
                return McpToolResult.ok(info.toString());
            }
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- server_list ----------
    private static class ServerListTool extends BaseTool {
        ServerListTool(Context context) { super(context); }
        @Override public String getName() { return "server_list"; }
        @Override public String getDescription() { return "获取当前账号下的简幻欢服务器列表，得到服务器id与CPU,RAM(GB),DISK(GB)信息"; }
        @Override public JSONObject getInputSchema() { return emptySchema(); }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            String token = requireToken();
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new UserApi(appContext).getInstanceList(token, new UserApi.InstanceCallback() {
                        @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- server_detail ----------
    private static class ServerDetailTool extends BaseTool {
        ServerDetailTool(Context context) { super(context); }
        @Override public String getName() { return "server_detail"; }
        @Override public String getDescription() { return "获取指定简幻欢服务器的详细信息 \"last_paid_time\"为最后付费时间，加7天则为销毁日期"; }
        @Override public JSONObject getInputSchema() { return singleIntSchema("server_id", "服务器 ID"); }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            String token = requireToken();
            int serverId = requireServerId(args);
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new MainApi(appContext).getInstanceDetail(token, String.valueOf(serverId), new MainApi.Callback() {
                        @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- server_start/stop/restart/kill ----------
    private static class ServerPowerTool extends BaseTool {
        private final String actionName;
        private final String action;
        private final String description;

        ServerPowerTool(Context context, String name, String action, String description) {
            super(context);
            this.actionName = name;
            this.action = action;
            this.description = description;
        }

        @Override public String getName() { return actionName; }
        @Override public String getDescription() { return description; }
        @Override public JSONObject getInputSchema() { return singleIntSchema("server_id", "服务器 ID"); }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            String token = requireToken();
            int serverId = requireServerId(args);
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new PowerApi(appContext).powerControl(token, serverId, action, new PowerApi.Callback() {
                        @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- server_specs ----------
    private static class ServerSpecsTool extends BaseTool {
        ServerSpecsTool(Context context) { super(context); }
        @Override public String getName() { return "server_specs"; }
        @Override public String getDescription() {
            return "查询指定镜像版本可购买的实例规格（CPU/内存/磁盘/价格/积分），创建服务器前先用它拿到 spec_id。";
        }
        @Override public JSONObject getInputSchema() {
            return schema(new JSONArray().put("version_id"),
                    "version_id", "integer", "镜像版本 ID（AutoInstall 镜像取 custom_version_id，例如 1495）",
                    "kind_id", "integer", "镜像类别 ID，AutoInstall 为 140，默认 140",
                    "custom", "boolean", "是否自定义镜像，默认 true");
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            String token = requireToken();
            if (!args.has("version_id")) {
                throw new McpToolException("缺少必需参数: version_id");
            }
            int versionId = args.optInt("version_id");
            int kindId = args.optInt("kind_id", 140);
            boolean custom = args.optBoolean("custom", true);
            JSONObject data = awaitCall(CServerApi.getSpecList(custom, versionId, kindId, token));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- server_create ----------
    private static class ServerCreateTool extends BaseTool {
        ServerCreateTool(Context context) { super(context); }
        @Override public String getName() { return "server_create"; }
        @Override public String getDescription() {
            return "创建新的简幻欢实例（会扣除积分，危险操作，要求经过用户审批）。"
                    + "spec_id 通过 server_specs 获取；创建后可再写入 inst.json 完成 Minecraft 版本安装。";
        }
        @Override public JSONObject getInputSchema() {
            return schema(new JSONArray().put("version_id").put("spec_id"),
                    "version_id", "integer", "镜像版本 ID",
                    "spec_id", "integer", "实例规格 ID（server_specs 返回的 item id）",
                    "custom", "boolean", "是否自定义镜像，默认 true");
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            String token = requireToken();
            if (!args.has("version_id")) {
                throw new McpToolException("缺少必需参数: version_id");
            }
            if (!args.has("spec_id")) {
                throw new McpToolException("缺少必需参数: spec_id");
            }
            int versionId = args.optInt("version_id");
            int specId = args.optInt("spec_id");
            boolean custom = args.optBoolean("custom", true);
            JSONObject data = awaitCall(CServerApi.createInstance(custom, versionId, specId, token));
            return McpToolResult.ok("创建成功：" + data.toString()
                    + "\n提示：Minecraft 版本与模组加载器需要写入实例根目录的 inst.json 后开服生效。");
        }
    }

    // ---------- tasks_list ----------
    private static class TasksListTool extends BaseTool {
        TasksListTool(Context context) { super(context); }
        @Override public String getName() { return "tasks_list"; }
        @Override public String getDescription() {
            return "获取指定服务器当前的任务队列状态（running=执行中，waiting=排队中）。"
                    + "注意：判断镜像任务是否彻底完成建议看 server_detail 的 have_task 字段，false 表示没有未完成任务。";
        }
        @Override public JSONObject getInputSchema() { return singleIntSchema("server_id", "服务器 ID"); }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            requireToken();
            int serverId = requireServerId(args);
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new TasksApi().getTasks(appContext, serverId, new TasksApi.Callback() {
                        @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- file_list ----------
    private static class FileListTool extends BaseTool {
        FileListTool(Context context) { super(context); }
        @Override public String getName() { return "file_list"; }
        @Override public String getDescription() { return "列出简幻欢服务器指定目录中的文件"; }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject sid = new JSONObject();
                sid.put("type", "integer");
                sid.put("description", "服务器 ID");
                props.put("server_id", sid);
                JSONObject path = new JSONObject();
                path.put("type", "string");
                path.put("description", "目录路径，例如 /");
                props.put("path", path);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("server_id").put("path"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            String token = requireToken();
            int serverId = requireServerId(args);
            String path = args.optString("path", "/");
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new FileApi().getFileList(appContext, serverId, path, new FileApi.Callback() {
                        @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- file_search ----------
    private static class FileSearchTool extends BaseTool {
        private static final int MAX_DIRS = 500;

        FileSearchTool(Context context) { super(context); }
        @Override public String getName() { return "file_search"; }
        @Override public String getDescription() {
            return "在简幻欢服务器指定目录下按文件名搜索文件。pattern 直接输入关键词时按“包含”匹配文件名，"
                    + "支持通配符（* 任意序列、? 单字符，通配符需匹配整个文件名，如 *.jar），regex=true 时按正则包含匹配；"
                    + "recursive=true 时递归搜索子目录；min_size/max_size（单位字节，-1 表示不限制）可按大小过滤。";
        }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject sid = new JSONObject();
                sid.put("type", "integer");
                sid.put("description", "服务器 ID");
                props.put("server_id", sid);
                JSONObject path = new JSONObject();
                path.put("type", "string");
                path.put("description", "搜索起始目录，例如 /");
                props.put("path", path);
                JSONObject pattern = new JSONObject();
                pattern.put("type", "string");
                pattern.put("description", "文件名关键词或匹配表达式，直接输入关键词按包含匹配；如 *.jar（通配符需匹配整个文件名）或 config(?).yml");
                props.put("pattern", pattern);
                JSONObject recursive = new JSONObject();
                recursive.put("type", "boolean");
                recursive.put("description", "是否递归搜索子目录，默认 false");
                props.put("recursive", recursive);
                JSONObject regex = new JSONObject();
                regex.put("type", "boolean");
                regex.put("description", "pattern 是否按正则表达式解析，默认 false（通配符）");
                props.put("regex", regex);
                JSONObject caseSensitive = new JSONObject();
                caseSensitive.put("type", "boolean");
                caseSensitive.put("description", "是否区分大小写，默认 false");
                props.put("case_sensitive", caseSensitive);
                JSONObject minSize = new JSONObject();
                minSize.put("type", "number");
                minSize.put("description", "最小文件大小（字节），-1 或缺省表示任意");
                props.put("min_size", minSize);
                JSONObject maxSize = new JSONObject();
                maxSize.put("type", "number");
                maxSize.put("description", "最大文件大小（字节），-1 或缺省表示任意");
                props.put("max_size", maxSize);
                JSONObject limit = new JSONObject();
                limit.put("type", "integer");
                limit.put("description", "最多返回条数，默认 200，上限 500");
                props.put("limit", limit);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("server_id").put("path").put("pattern"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            requireToken();
            int serverId = requireServerId(args);
            String root = args.optString("path", "/");
            String pattern = args.optString("pattern", "").trim();
            if (pattern.isEmpty()) {
                throw new McpToolException("缺少必需参数: pattern");
            }
            FileSearchEngine.Options options = new FileSearchEngine.Options();
            options.pattern = pattern;
            options.recursive = args.optBoolean("recursive", false);
            options.regex = args.optBoolean("regex", false);
            options.caseSensitive = args.optBoolean("case_sensitive", false);
            long minSize = (long) args.optDouble("min_size", -1d);
            long maxSize = (long) args.optDouble("max_size", -1d);
            if (minSize >= 0 || maxSize >= 0) {
                options.sizeEnabled = true;
                options.minBytes = minSize;
                options.maxBytes = maxSize;
            }
            int limit = Math.max(1, Math.min(500, args.optInt("limit", 200)));
            FileSearchEngine.Matcher matcher;
            try {
                matcher = FileSearchEngine.buildMatcher(options);
            } catch (java.util.regex.PatternSyntaxException e) {
                throw new McpToolException("pattern 无效: " + e.getDescription());
            }

            List<FileSearchEngine.Match> results = new ArrayList<>();
            List<String> queue = new ArrayList<>();
            Set<String> visited = new HashSet<>();
            queue.add(root);
            String error = null;
            while (!queue.isEmpty() && results.size() < limit && visited.size() < MAX_DIRS) {
                String dir = queue.remove(0);
                if (!visited.add(dir)) {
                    continue;
                }
                final String currentDir = dir;
                JSONObject data;
                try {
                    data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                            new FileApi().getFileList(appContext, serverId, currentDir, new FileApi.Callback() {
                                @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                                @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                            }));
                } catch (McpToolException e) {
                    // 单个目录失败跳过，继续搜索其余目录
                    if (visited.size() == 1) {
                        error = e.getMessage();
                        break;
                    }
                    continue;
                }
                try {
                    JSONArray list = data.getJSONArray("list");
                    for (int i = 0; i < list.length() && results.size() < limit; i++) {
                        JSONObject obj = list.getJSONObject(i);
                        String name = obj.optString("name");
                        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) continue;
                        boolean isFile = obj.optBoolean("file", true);
                        long size = isFile ? obj.optLong("size", 0L) : 0L;
                        if (matcher.matches(name) && FileSearchEngine.sizeMatches(options, size)) {
                            results.add(new FileSearchEngine.Match(
                                    FileSearchEngine.joinPath(dir, name), name, !isFile, size));
                        }
                        if (options.recursive && !isFile) {
                            queue.add(FileSearchEngine.joinPath(dir, name));
                        }
                    }
                } catch (Exception ignored) {
                }
            }

            JSONObject out = new JSONObject();
            try {
                out.put("count", results.size());
                out.put("truncated", !queue.isEmpty() || visited.size() >= MAX_DIRS);
                out.put("searched_dirs", visited.size());
                if (error != null) {
                    out.put("error", error);
                }
                JSONArray arr = new JSONArray();
                for (FileSearchEngine.Match m : results) {
                    JSONObject item = new JSONObject();
                    item.put("path", m.path);
                    item.put("name", m.name);
                    item.put("dir", m.dir);
                    item.put("size", m.size);
                    arr.put(item);
                }
                out.put("list", arr);
            } catch (Exception ignored) {}
            return McpToolResult.ok(out.toString());
        }
    }

    // ---------- file_read ----------
    private static class FileReadTool extends BaseTool {
        FileReadTool(Context context) { super(context); }
        @Override public String getName() { return "file_read"; }
        @Override public String getDescription() { return "读取简幻欢服务器上的文件内容，内容过大时会被截断"; }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject sid = new JSONObject();
                sid.put("type", "integer");
                sid.put("description", "服务器 ID");
                props.put("server_id", sid);
                JSONObject path = new JSONObject();
                path.put("type", "string");
                path.put("description", "服务器上的文件路径");
                props.put("path", path);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("server_id").put("path"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            String token = requireToken();
            int serverId = requireServerId(args);
            String path = args.optString("path");
            if (path == null || path.isEmpty()) {
                throw new McpToolException("缺少必需参数: path");
            }
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new FileApi().fetchFileContent(appContext, serverId, path, new FileCallback() {
                        @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            String content = data.optString("content", data.toString());
            final int MAX_LEN = 64 * 1024;
            if (content.length() > MAX_LEN) {
                content = content.substring(0, MAX_LEN) + "\n\n... (truncated)";
            }
            return McpToolResult.ok(content);
        }
    }

    // ---------- file_read_lines ----------
    private static class FileReadLinesTool extends BaseTool {
        private static final int MAX_LINES_PER_CALL = 500;

        FileReadLinesTool(Context context) { super(context); }
        @Override public String getName() { return "file_read_lines"; }
        @Override public String getDescription() {
            return "按行读取服务器上的文本文件，返回形如 `12| 内容` 的带行号片段，便于配合 file_replace_lines 精确替换指定行。";
        }
        @Override public JSONObject getInputSchema() {
            return schema(new JSONArray().put("server_id").put("path"),
                    "server_id", "integer", "服务器 ID",
                    "path", "string", "文件路径",
                    "start_line", "integer", "起始行号，从 1 开始，默认 1",
                    "end_line", "integer", "结束行号（含），缺省为 start_line + 199",
                    "max_lines", "integer", "本次最多返回行数，默认 200，上限 500");
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            requireToken();
            int serverId = requireServerId(args);
            String path = args.optString("path", "");
            if (path.isEmpty()) {
                throw new McpToolException("缺少必需参数: path");
            }
            String content = readRemoteFile(serverId, path);
            if (content.length() > MAX_TEXT_EDIT_CHARS) {
                throw new McpToolException("文件过大（约 " + (content.length() / 1024)
                        + " KB），行级工具最多处理 2MB 文本，请改用 file_search 或分段处理");
            }
            String[] lines = content.split("\n", -1);
            int total = lines.length;
            int start = Math.max(1, args.optInt("start_line", 1));
            int maxLines = Math.max(1, Math.min(MAX_LINES_PER_CALL, args.optInt("max_lines", 200)));
            int end = args.optInt("end_line", 0);
            if (end <= 0) {
                end = start + maxLines - 1;
            }
            if (end < start) {
                end = start;
            }
            end = Math.min(end, total);
            if (start > total) {
                return McpToolResult.ok("文件共 " + total + " 行，起始行 " + start + " 超出范围");
            }
            if (end - start + 1 > maxLines) {
                end = start + maxLines - 1;
            }
            StringBuilder sb = new StringBuilder();
            sb.append("共 ").append(total).append(" 行，显示 ").append(start).append('-').append(end).append('\n');
            for (int i = start; i <= end; i++) {
                sb.append(i).append("| ").append(lines[i - 1]).append('\n');
            }
            return McpToolResult.ok(sb.toString());
        }
    }

    // ---------- file_replace_lines ----------
    private static class FileReplaceLinesTool extends BaseTool {
        FileReplaceLinesTool(Context context) { super(context); }
        @Override public String getName() { return "file_replace_lines"; }
        @Override public String getDescription() {
            return "替换服务器文本文件中指定行区间的文本（行号从 1 开始、含首尾）；content 为空表示删除这些行，"
                    + "可用换行写入多行。建议先用 file_read_lines 确认行号。";
        }
        @Override public JSONObject getInputSchema() {
            return schema(new JSONArray().put("server_id").put("path").put("start_line").put("end_line"),
                    "server_id", "integer", "服务器 ID",
                    "path", "string", "文件路径",
                    "start_line", "integer", "起始行号，从 1 开始",
                    "end_line", "integer", "结束行号（含），与 start_line 相同表示只替换一行",
                    "content", "string", "替换后的文本；空字符串表示删除该行区间");
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            requireToken();
            int serverId = requireServerId(args);
            String path = args.optString("path", "");
            if (path.isEmpty()) {
                throw new McpToolException("缺少必需参数: path");
            }
            if (!args.has("start_line")) {
                throw new McpToolException("缺少必需参数: start_line");
            }
            int start = args.optInt("start_line");
            if (start <= 0) {
                throw new McpToolException("start_line 必须大于 0");
            }
            int end = Math.max(start, args.optInt("end_line", start));
            String replacement = args.optString("content", "");

            String original = readRemoteFile(serverId, path);
            if (original.length() > MAX_TEXT_EDIT_CHARS) {
                throw new McpToolException("文件过大（约 " + (original.length() / 1024)
                        + " KB），行级工具最多处理 2MB 文本，请改用 SFTP 编辑器修改");
            }
            boolean crlf = original.contains("\r\n");
            String[] lines = original.split("\n", -1);
            if (start > lines.length + 1) {
                throw new McpToolException("start_line 超出范围（文件共 " + lines.length + " 行）");
            }
            end = Math.min(end, lines.length);

            List<String> merged = new ArrayList<>();
            for (int i = 0; i < start - 1; i++) {
                merged.add(lines[i]);
            }
            if (!replacement.isEmpty()) {
                // 原文件是 CRLF 时把替换文本的换行也补齐，避免写出混合行尾
                String text = crlf
                        ? replacement.replace("\r\n", "\n").replace("\n", "\r\n")
                        : replacement;
                merged.addAll(Arrays.asList(text.split("\n", -1)));
            }
            for (int i = end; i < lines.length; i++) {
                merged.add(lines[i]);
            }

            StringBuilder joined = new StringBuilder();
            for (int i = 0; i < merged.size(); i++) {
                if (i > 0) {
                    joined.append('\n');
                }
                joined.append(merged.get(i));
            }
            writeRemoteFile(serverId, path, joined.toString());

            int removed = end - start + 1;
            int added = replacement.isEmpty() ? 0 : replacement.split("\n", -1).length;
            return McpToolResult.ok("已替换第 " + start + '-' + end + " 行（原 " + removed
                    + " 行 → 新 " + added + " 行），文件现在共 " + merged.size() + " 行");
        }
    }

    // ---------- file_write ----------
    private static class FileWriteTool extends BaseTool {
        FileWriteTool(Context context) { super(context); }
        @Override public String getName() { return "file_write"; }
        @Override public String getDescription() { return "覆盖写入简幻欢服务器上的文件，建议先通过 file_read 查看原文件"; }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject sid = new JSONObject();
                sid.put("type", "integer");
                sid.put("description", "服务器 ID");
                props.put("server_id", sid);
                JSONObject path = new JSONObject();
                path.put("type", "string");
                path.put("description", "服务器上的文件路径");
                props.put("path", path);
                JSONObject content = new JSONObject();
                content.put("type", "string");
                content.put("description", "要写入的文件内容");
                props.put("content", content);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("server_id").put("path").put("content"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            String token = requireToken();
            int serverId = requireServerId(args);
            String path = args.optString("path");
            String content = args.optString("content");
            if (path.isEmpty()) throw new McpToolException("缺少 path");
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new FileApi().saveFileContent(appContext, serverId, path, content, new FileCallback() {
                        @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- file_delete ----------
    private static class FileDeleteTool extends BaseTool {
        FileDeleteTool(Context context) { super(context); }
        @Override public String getName() { return "file_delete"; }
        @Override public String getDescription() { return "删除简幻欢服务器上的文件或文件夹（危险操作，不可恢复，要求经过用户审批才能执行）"; }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject sid = new JSONObject();
                sid.put("type", "integer");
                sid.put("description", "服务器 ID");
                props.put("server_id", sid);
                JSONObject path = new JSONObject();
                path.put("type", "string");
                path.put("description", "要删除的文件或文件夹路径，如 /plugins/bad.jar");
                props.put("path", path);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("server_id").put("path"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            requireToken();
            int serverId = requireServerId(args);
            String path = args.optString("path");
            if (path.isEmpty()) throw new McpToolException("缺少 path");
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new FileApi().deleteFileOrFolderBatch(appContext, serverId,
                            Collections.singletonList(path), new FileApi.Callback() {
                                @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                                @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                            }));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- file_move (剪贴) ----------
    private static class FileMoveTool extends BaseTool {
        FileMoveTool(Context context) { super(context); }
        @Override public String getName() { return "file_move"; }
        @Override public String getDescription() { return "把简幻欢服务器上的文件或文件夹移动到目标目录"; }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject sid = new JSONObject();
                sid.put("type", "integer");
                sid.put("description", "服务器 ID");
                props.put("server_id", sid);
                JSONObject path = new JSONObject();
                path.put("type", "string");
                path.put("description", "要移动的文件路径，如 /plugins/old.jar");
                props.put("path", path);
                JSONObject target = new JSONObject();
                target.put("type", "string");
                target.put("description", "目标目录，如 /plugins/backup");
                props.put("target", target);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("server_id").put("path").put("target"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            requireToken();
            int serverId = requireServerId(args);
            String path = args.optString("path");
            String target = args.optString("target");
            if (path.isEmpty()) throw new McpToolException("缺少 path");
            if (target.isEmpty()) throw new McpToolException("缺少 target");
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new FileApi().moveFileOrFolder(appContext, serverId, path, target, new FileApi.Callback() {
                        @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- file_copy ----------
    private static class FileCopyTool extends BaseTool {
        FileCopyTool(Context context) { super(context); }
        @Override public String getName() { return "file_copy"; }
        @Override public String getDescription() { return "在简幻欢服务器上创建文件或文件夹的副本"; }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject sid = new JSONObject();
                sid.put("type", "integer");
                sid.put("description", "服务器 ID");
                props.put("server_id", sid);
                JSONObject path = new JSONObject();
                path.put("type", "string");
                path.put("description", "要复制的文件路径，如 /plugins/config.yml");
                props.put("path", path);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("server_id").put("path"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            requireToken();
            int serverId = requireServerId(args);
            String path = args.optString("path");
            if (path.isEmpty()) throw new McpToolException("缺少 path");
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new FileApi().copyFileOrFolder(appContext, serverId, path, new FileApi.Callback() {
                        @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- file_rename ----------
    private static class FileRenameTool extends BaseTool {
        FileRenameTool(Context context) { super(context); }
        @Override public String getName() { return "file_rename"; }
        @Override public String getDescription() { return "重命名简幻欢服务器上的文件或文件夹"; }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject sid = new JSONObject();
                sid.put("type", "integer");
                sid.put("description", "服务器 ID");
                props.put("server_id", sid);
                JSONObject origin = new JSONObject();
                origin.put("type", "string");
                origin.put("description", "源文件完整路径，如 /plugins/old.jar");
                props.put("origin", origin);
                JSONObject target = new JSONObject();
                target.put("type", "string");
                target.put("description", "新文件完整路径，如 /plugins/new.jar");
                props.put("target", target);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("server_id").put("origin").put("target"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            requireToken();
            int serverId = requireServerId(args);
            String origin = args.optString("origin");
            String target = args.optString("target");
            if (origin.isEmpty()) throw new McpToolException("缺少 origin");
            if (target.isEmpty()) throw new McpToolException("缺少 target");
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new FileApi().renameFile(appContext, serverId, origin, target, new FileApi.Callback() {
                        @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- file_fix_permissions ----------
    private static class FileFixPermissionsTool extends BaseTool {
        FileFixPermissionsTool(Context context) { super(context); }
        @Override public String getName() { return "file_fix_permissions"; }
        @Override public String getDescription() { return "修复简幻欢服务器上文件的权限和中文名（工具箱操作，执行后会有一段时间无法操作服务器）"; }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject sid = new JSONObject();
                sid.put("type", "integer");
                sid.put("description", "服务器 ID");
                props.put("server_id", sid);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("server_id"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            requireToken();
            int serverId = requireServerId(args);
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new FileApi().toolboxOperation(appContext, serverId, "fix_permission_and_charset", new FileApi.Callback() {
                        @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- file_create ----------
    private static class FileCreateTool extends BaseTool {
        FileCreateTool(Context context) { super(context); }
        @Override public String getName() { return "file_create"; }
        @Override public String getDescription() { return "在简幻欢服务器上新建文件或文件夹"; }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject sid = new JSONObject();
                sid.put("type", "integer");
                sid.put("description", "服务器 ID");
                props.put("server_id", sid);
                JSONObject type = new JSONObject();
                type.put("type", "string");
                type.put("enum", new JSONArray().put("file").put("folder"));
                type.put("description", "创建类型：file 或 folder");
                props.put("type", type);
                JSONObject root = new JSONObject();
                root.put("type", "string");
                root.put("description", "目标目录，如 /plugins");
                props.put("root", root);
                JSONObject name = new JSONObject();
                name.put("type", "string");
                name.put("description", "要创建的文件或文件夹名称");
                props.put("name", name);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("server_id").put("type").put("root").put("name"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            requireToken();
            int serverId = requireServerId(args);
            String type = args.optString("type");
            String root = args.optString("root");
            String name = args.optString("name");
            if (!"file".equals(type) && !"folder".equals(type)) {
                throw new McpToolException("type 必须是 file 或 folder");
            }
            if (root.isEmpty()) throw new McpToolException("缺少 root");
            if (name.isEmpty()) throw new McpToolException("缺少 name");
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new FileApi().createFileOrFolder(appContext, serverId, type, root, name, new FileApi.Callback() {
                        @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- file_unzip ----------
    private static class FileUnzipTool extends BaseTool {
        FileUnzipTool(Context context) { super(context); }
        @Override public String getName() { return "file_unzip"; }
        @Override public String getDescription() {
            return "解压服务器上的压缩包到指定目录（支持面板支持的 zip / 7z 等格式）。";
        }
        @Override public JSONObject getInputSchema() {
            return schema(new JSONArray().put("server_id").put("root").put("file"),
                    "server_id", "integer", "服务器 ID",
                    "root", "string", "解压目标目录，例如 /plugins",
                    "file", "string", "要解压的文件名，例如 compressed2025.7z");
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            requireToken();
            int serverId = requireServerId(args);
            String root = args.optString("root", "/");
            String file = args.optString("file", "");
            if (file.isEmpty()) {
                throw new McpToolException("缺少必需参数: file");
            }
            JSONObject data = bridge.await(McpConstants.AI_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new FileApi().unzipFile(appContext, serverId, root, file, new FileApi.Callback() {
                        @Override public void onSuccess(JSONObject d) { ok.accept(d); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            return McpToolResult.ok("已提交解压任务：" + data.toString());
        }
    }

    // ---------- file_download ----------
    private static class FileDownloadTool extends BaseTool {
        FileDownloadTool(Context context) { super(context); }
        @Override public String getName() { return "file_download"; }
        @Override public String getDescription() {
            return "换取服务器文件的下载直链（临时 URL），由调用方自行下载；链接有效期短，过期需重新获取。";
        }
        @Override public JSONObject getInputSchema() {
            return schema(new JSONArray().put("server_id").put("path"),
                    "server_id", "integer", "服务器 ID",
                    "path", "string", "文件路径，例如 /plugins/config.yml");
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            requireToken();
            int serverId = requireServerId(args);
            final String path = args.optString("path", "");
            if (path.isEmpty()) {
                throw new McpToolException("缺少必需参数: path");
            }
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new FileApi().resolveDownloadLink(appContext, serverId, path, new FileTransferApi.LinkCallback() {
                        @Override
                        public void onLink(String url) {
                            JSONObject o = new JSONObject();
                            try {
                                o.put("path", path);
                                o.put("url", url);
                                o.put("note", "临时直链，有效期短，请尽快下载");
                            } catch (Exception ignored) {}
                            ok.accept(o);
                        }

                        @Override
                        public void onFailure(String errorMsg) {
                            fail.accept(errorMsg);
                        }
                    }));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- file_upload ----------
    private static class FileUploadTool extends BaseTool {
        FileUploadTool(Context context) { super(context); }
        @Override public String getName() { return "file_upload"; }
        @Override public String getDescription() {
            return "申请一个上传地址并直接返回（要求经过用户审批），由调用方自己把文件 POST 上去，App 不中转文件内容。"
                    + "上传用 multipart/form-data，文件字段名 files；链接一次性且有效期短，每次上传前重新申请。";
        }
        @Override public JSONObject getInputSchema() {
            return schema(new JSONArray().put("server_id"),
                    "server_id", "integer", "服务器 ID",
                    "dir", "string", "目标目录，默认 /，例如 /plugins/");
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            requireToken();
            int serverId = requireServerId(args);
            String dir = normalizeDir(args.optString("dir", "/"));
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new FileApi().requestUploadLink(appContext, serverId, new FileApi.Callback() {
                        @Override public void onSuccess(JSONObject d) { ok.accept(d); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            String link = data.optString("link", "");
            if (link.isEmpty()) {
                throw new McpToolException("申请上传地址失败：响应中没有 link");
            }
            JSONObject out = new JSONObject();
            try {
                out.put("upload_url", withDirectory(link, dir));
                out.put("directory", dir);
                out.put("method", "POST");
                out.put("content_type", "multipart/form-data");
                out.put("file_field", "files");
                out.put("note", "临时上传地址，请尽快上传；每次上传前重新调用本工具。多文件用同一字段名 files 重复提交。");
            } catch (Exception ignored) {}
            return McpToolResult.ok(out.toString());
        }

        private static String normalizeDir(String dir) {
            if (dir == null || dir.trim().isEmpty()) {
                return "/";
            }
            String d = dir.trim();
            if (!d.startsWith("/")) {
                d = "/" + d;
            }
            if (!d.endsWith("/")) {
                d = d + "/";
            }
            return d;
        }

        /** 把目标目录拼进上传地址，省得调用方自己记 query 参数。 */
        private static String withDirectory(String link, String dir) {
            okhttp3.HttpUrl url = okhttp3.HttpUrl.parse(link);
            if (url == null) {
                return link;
            }
            return url.newBuilder().addQueryParameter("directory", dir).build().toString();
        }
    }

    // ---------- plan_list ----------
    private static class PlanListTool extends BaseTool {
        PlanListTool(Context context) { super(context); }
        @Override public String getName() { return "plan_list"; }
        @Override public String getDescription() { return "列出指定简幻欢服务器上的计划任务，返回任务id、命令、执行时间、是否循环及循环间隔"; }
        @Override public JSONObject getInputSchema() { return singleIntSchema("server_id", "服务器 ID"); }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            String token = requireToken();
            int serverId = requireServerId(args);
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new PlanAPI().listPlans(token, serverId, new PlanAPI.Callback() {
                        @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- plan_create ----------
    private static class PlanCreateTool extends BaseTool {
        PlanCreateTool(Context context) { super(context); }
        @Override public String getName() { return "plan_create"; }
        @Override public String getDescription() { return "在指定简幻欢服务器上创建计划任务，定时执行命令。time 为东八区时间，格式 yyyy-MM-dd HH:mm（如 2026-08-09 22:00）；interval 为可选循环间隔（秒），范围 1800（30分钟）到 8640000（100天）"; }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject sid = new JSONObject();
                sid.put("type", "integer");
                sid.put("description", "服务器 ID");
                props.put("server_id", sid);
                JSONObject command = new JSONObject();
                command.put("type", "string");
                command.put("description", "要定时执行的命令，可用 <POWER_ON> <POWER_OFF> <RESTART> 代表开关机/重启");
                props.put("command", command);
                JSONObject time = new JSONObject();
                time.put("type", "string");
                time.put("description", "首次执行时间（东八区），格式 yyyy-MM-dd HH:mm，如 2026-08-09 22:00");
                props.put("time", time);
                JSONObject interval = new JSONObject();
                interval.put("type", "integer");
                interval.put("description", "循环执行间隔（秒），范围 1800（30分钟）到 8640000（100天），不传则不循环");
                props.put("interval", interval);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("server_id").put("command").put("time"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            String token = requireToken();
            int serverId = requireServerId(args);
            String command = args.optString("command");
            String time = args.optString("time");
            if (command.isEmpty()) throw new McpToolException("缺少 command");
            if (time.isEmpty()) throw new McpToolException("缺少 time");
            Integer interval = args.has("interval") ? args.optInt("interval") : null;
            if (interval != null && (interval < 1800 || interval > 8640000)) {
                throw new McpToolException("interval 必须在 1800（30分钟）到 8640000（100天）之间");
            }
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new PlanAPI().createPlan(token, serverId, command, time, interval, new PlanAPI.Callback() {
                        @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- plan_delete ----------
    private static class PlanDeleteTool extends BaseTool {
        PlanDeleteTool(Context context) { super(context); }
        @Override public String getName() { return "plan_delete"; }
        @Override public String getDescription() { return "删除指定简幻欢服务器上的计划任务（危险操作，不可恢复，要求经过用户审批才能执行）"; }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject sid = new JSONObject();
                sid.put("type", "integer");
                sid.put("description", "服务器 ID");
                props.put("server_id", sid);
                JSONObject planId = new JSONObject();
                planId.put("type", "integer");
                planId.put("description", "要删除的计划任务 ID（通过 plan_list 获取）");
                props.put("plan_id", planId);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("server_id").put("plan_id"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            String token = requireToken();
            int serverId = requireServerId(args);
            int planId = args.optInt("plan_id");
            if (planId <= 0) throw new McpToolException("缺少有效的 plan_id");
            JSONObject data = bridge.await(McpConstants.REGULAR_TOOL_TIMEOUT_MS, (ok, fail) ->
                    new PlanAPI().deletePlan(token, serverId, planId, new PlanAPI.Callback() {
                        @Override public void onSuccess(JSONObject data) { ok.accept(data); }
                        @Override public void onFailure(String errorMsg) { fail.accept(errorMsg); }
                    }));
            return McpToolResult.ok(data.toString());
        }
    }

    // ---------- terminal_get_logs ----------
    private static class TerminalGetLogsTool extends BaseTool {
        TerminalGetLogsTool(Context context) { super(context); }
        @Override public String getName() { return "terminal_get_logs"; }
        @Override public String getDescription() { return "获取简幻欢服务器终端的最近日志（最后 N 行）"; }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject sid = new JSONObject();
                sid.put("type", "integer");
                sid.put("description", "服务器 ID");
                props.put("server_id", sid);
                JSONObject lines = new JSONObject();
                lines.put("type", "integer");
                lines.put("description", "获取最后多少行，如 50");
                lines.put("minimum", 1);
                props.put("lines", lines);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("server_id").put("lines"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            requireToken();
            int serverId = requireServerId(args);
            int lines = args.optInt("lines", 50);
            if (lines <= 0) throw new McpToolException("lines 必须大于 0");

            TerminalWebSocketManager term = TerminalWebSocketManager.getInstance();
            if (!term.isConnectedTo(serverId)) {
                ensureTerminalConnected(term, appContext, serverId);
            }
            java.util.List<String> logs = term.getRecentLogLines(lines);
            if (logs.isEmpty()) {
                return McpToolResult.ok("（暂无终端日志）");
            }
            return McpToolResult.ok(String.join("\n", logs));
        }
    }

    // ---------- terminal_send_command ----------
    private static class TerminalSendCommandTool extends BaseTool {
        TerminalSendCommandTool(Context context) { super(context); }
        @Override public String getName() { return "terminal_send_command"; }
        @Override public String getDescription() { return "向简幻欢服务器终端发送命令，可选等待几秒后返回最近日志"; }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject sid = new JSONObject();
                sid.put("type", "integer");
                sid.put("description", "服务器 ID");
                props.put("server_id", sid);
                JSONObject command = new JSONObject();
                command.put("type", "string");
                command.put("description", "要发送的命令，如 say hello");
                props.put("command", command);
                JSONObject waitSeconds = new JSONObject();
                waitSeconds.put("type", "integer");
                waitSeconds.put("description", "发送后等待的秒数");
                waitSeconds.put("minimum", 0);
                props.put("wait_seconds", waitSeconds);
                JSONObject lines = new JSONObject();
                lines.put("type", "integer");
                lines.put("description", "返回最后多少行日志；传 0 则不获取日志");
                lines.put("minimum", 0);
                props.put("lines", lines);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("server_id").put("command"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            requireToken();
            int serverId = requireServerId(args);
            String command = args.optString("command");
            int waitSeconds = args.optInt("wait_seconds", 0);
            int lines = args.optInt("lines", 0);
            if (command.isEmpty()) throw new McpToolException("缺少 command");
            if (waitSeconds < 0) waitSeconds = 0;
            if (lines < 0) lines = 0;

            TerminalWebSocketManager term = TerminalWebSocketManager.getInstance();
            if (!term.isConnectedTo(serverId)) {
                ensureTerminalConnected(term, appContext, serverId);
            }
            if (!term.sendCommand(serverId, command)) {
                return McpToolResult.error("命令发送失败（终端未连接或命令为空）");
            }
            if (waitSeconds > 0) {
                try {
                    Thread.sleep(waitSeconds * 1000L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            StringBuilder sb = new StringBuilder("命令已发送: ").append(command);
            if (lines > 0) {
                java.util.List<String> logs = term.getRecentLogLines(lines);
                if (!logs.isEmpty()) {
                    sb.append("\n\n").append(String.join("\n", logs));
                }
            }
            return McpToolResult.ok(sb.toString());
        }
    }

    // ---------- quick_command_list ----------
    private static class QuickCommandListTool extends BaseTool {
        QuickCommandListTool(Context context) { super(context); }
        @Override public String getName() { return "quick_command_list"; }
        @Override public String getDescription() { return "列出所有本地自定义快捷指令（一键命令），返回每条指令的索引、名称、动作列表，可配合 quick_command_update / quick_command_delete 使用"; }
        @Override public JSONObject getInputSchema() { return emptySchema(); }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            List<QuickCommandNode> commands = new QuickCommandStorage(appContext).loadAll();
            JSONArray arr = new JSONArray();
            for (int i = 0; i < commands.size(); i++) {
                QuickCommandNode node = commands.get(i);
                JSONObject obj = new JSONObject();
                try {
                    obj.put("index", i);
                    obj.put("name", node.name != null ? node.name : "");
                    JSONArray actions = new JSONArray();
                    if (node.actions != null) {
                        for (String a : node.actions) {
                            actions.put(a != null ? a : "");
                        }
                    }
                    obj.put("actions", actions);
                    obj.put("delay", node.delay);
                    obj.put("quote", node.quote);
                } catch (Exception ignored) {}
                arr.put(obj);
            }
            return McpToolResult.ok(arr.toString());
        }
    }

    // ---------- quick_command_create ----------
    private static class QuickCommandCreateTool extends BaseTool {
        QuickCommandCreateTool(Context context) { super(context); }
        @Override public String getName() { return "quick_command_create"; }
        @Override public String getDescription() { return "创建新的本地自定义快捷指令（一键命令）。actions 为命令动作列表，每项是一个命令模板，可用 !{1} !{2} 作为参数占位符，如 [\"op !{1}\", \"say 欢迎\"]；delay 表示动作之间是否延迟；quote 表示参数值是否加引号"; }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject name = new JSONObject();
                name.put("type", "string");
                name.put("description", "指令名称");
                props.put("name", name);
                JSONObject actions = new JSONObject();
                actions.put("type", "array");
                actions.put("items", new JSONObject().put("type", "string"));
                actions.put("description", "命令动作列表，每项是一个命令模板");
                props.put("actions", actions);
                JSONObject delay = new JSONObject();
                delay.put("type", "boolean");
                delay.put("description", "动作之间是否需要延迟");
                props.put("delay", delay);
                JSONObject quote = new JSONObject();
                quote.put("type", "boolean");
                quote.put("description", "参数值是否需要加引号");
                props.put("quote", quote);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("name").put("actions"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            String name = args.optString("name");
            if (name.isEmpty()) throw new McpToolException("缺少 name");
            JSONArray actionsArray = args.optJSONArray("actions");
            if (actionsArray == null || actionsArray.length() == 0) {
                throw new McpToolException("缺少 actions，且不能为空");
            }
            QuickCommandNode node = new QuickCommandNode();
            node.type = "item";
            node.isCustom = true;
            node.name = name;
            node.delay = args.optBoolean("delay", false);
            node.quote = args.optBoolean("quote", false);
            node.actions = new ArrayList<>();
            for (int i = 0; i < actionsArray.length(); i++) {
                String a = actionsArray.optString(i, "");
                if (a.isEmpty()) {
                    throw new McpToolException("actions 不能包含空命令");
                }
                node.actions.add(a);
            }
            new QuickCommandStorage(appContext).add(node);
            return McpToolResult.ok("已创建快捷指令「" + name + "」");
        }
    }

    // ---------- quick_command_update ----------
    private static class QuickCommandUpdateTool extends BaseTool {
        QuickCommandUpdateTool(Context context) { super(context); }
        @Override public String getName() { return "quick_command_update"; }
        @Override public String getDescription() { return "更新已存在的本地自定义快捷指令。index 为指令索引（从 0 开始，通过 quick_command_list 获取）；传入需要更新的字段"; }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject index = new JSONObject();
                index.put("type", "integer");
                index.put("description", "要更新的指令索引（从 0 开始）");
                props.put("index", index);
                JSONObject name = new JSONObject();
                name.put("type", "string");
                name.put("description", "新的指令名称");
                props.put("name", name);
                JSONObject actions = new JSONObject();
                actions.put("type", "array");
                actions.put("items", new JSONObject().put("type", "string"));
                actions.put("description", "新的命令动作列表");
                props.put("actions", actions);
                JSONObject delay = new JSONObject();
                delay.put("type", "boolean");
                delay.put("description", "动作之间是否需要延迟");
                props.put("delay", delay);
                JSONObject quote = new JSONObject();
                quote.put("type", "boolean");
                quote.put("description", "参数值是否需要加引号");
                props.put("quote", quote);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("index"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            if (!args.has("index")) throw new McpToolException("缺少 index");
            QuickCommandStorage storage = new QuickCommandStorage(appContext);
            List<QuickCommandNode> commands = storage.loadAll();
            int index = args.optInt("index");
            if (index < 0 || index >= commands.size()) {
                throw new McpToolException("index " + index + " 超出范围（共 " + commands.size() + " 条）");
            }
            QuickCommandNode node = commands.get(index);
            if (args.has("name")) {
                String name = args.optString("name");
                if (name.isEmpty()) throw new McpToolException("name 不能为空");
                node.name = name;
            }
            if (args.has("actions")) {
                JSONArray actionsArray = args.optJSONArray("actions");
                if (actionsArray == null || actionsArray.length() == 0) {
                    throw new McpToolException("actions 不能为空");
                }
                List<String> newActions = new ArrayList<>();
                for (int i = 0; i < actionsArray.length(); i++) {
                    String a = actionsArray.optString(i, "");
                    if (a.isEmpty()) throw new McpToolException("actions 不能包含空命令");
                    newActions.add(a);
                }
                node.actions = newActions;
            }
            if (args.has("delay")) node.delay = args.optBoolean("delay");
            if (args.has("quote")) node.quote = args.optBoolean("quote");
            storage.update(index, node);
            return McpToolResult.ok("已更新快捷指令「" + node.name + "」");
        }
    }

    // ---------- quick_command_delete ----------
    private static class QuickCommandDeleteTool extends BaseTool {
        QuickCommandDeleteTool(Context context) { super(context); }
        @Override public String getName() { return "quick_command_delete"; }
        @Override public String getDescription() { return "删除本地自定义快捷指令（危险操作，不可恢复，要求经过用户审批才能执行）。index 为指令索引（从 0 开始，通过 quick_command_list 获取）"; }
        @Override public JSONObject getInputSchema() {
            JSONObject schema = new JSONObject();
            try {
                schema.put("type", "object");
                JSONObject props = new JSONObject();
                JSONObject index = new JSONObject();
                index.put("type", "integer");
                index.put("description", "要删除的指令索引（从 0 开始）");
                props.put("index", index);
                schema.put("properties", props);
                schema.put("required", new JSONArray().put("index"));
            } catch (Exception ignored) {}
            return schema;
        }
        @Override public McpToolResult invoke(JSONObject args) throws McpToolException {
            if (!args.has("index")) throw new McpToolException("缺少 index");
            QuickCommandStorage storage = new QuickCommandStorage(appContext);
            List<QuickCommandNode> commands = storage.loadAll();
            int index = args.optInt("index");
            if (index < 0 || index >= commands.size()) {
                throw new McpToolException("index " + index + " 超出范围（共 " + commands.size() + " 条）");
            }
            String name = commands.get(index).name != null ? commands.get(index).name : "";
            storage.delete(index);
            return McpToolResult.ok("已删除快捷指令「" + name + "」");
        }
    }

    /** 等待终端 WebSocket 连接就绪（最多 15s）。 */
    private static void ensureTerminalConnected(TerminalWebSocketManager term, Context ctx, int serverId) throws McpToolException {
        // 单例一次只连一台：若正连着别的服务器，先发 connect 会切过去
        term.connect(ctx, serverId, true);
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            if (term.isConnectedTo(serverId)) {
                return;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new McpToolException("终端连接超时");
    }
}