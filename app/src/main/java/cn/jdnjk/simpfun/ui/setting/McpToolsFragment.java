package cn.jdnjk.simpfun.ui.setting;

import android.Manifest;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import cn.jdnjk.simpfun.R;
import cn.jdnjk.simpfun.mcp.McpApprovalManager;
import cn.jdnjk.simpfun.mcp.McpApprovalStore;
import cn.jdnjk.simpfun.mcp.McpBuiltinTools;
import cn.jdnjk.simpfun.mcp.McpTool;
import cn.jdnjk.simpfun.mcp.McpToolCatalog;

/**
 * 按分类管理 MCP 工具：是否启用、是否需要通知二次确认，支持顶栏搜索。
 */
public class McpToolsFragment extends Fragment {

    private LinearLayout toolsContainer;
    private List<McpTool> allTools = new ArrayList<>();
    private String lastQuery = "";
    private boolean permissionRequested;

    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (!granted && getContext() != null) {
                    Toast.makeText(getContext(), "未授予通知权限，二次确认无法弹出", Toast.LENGTH_LONG).show();
                }
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.fragment_mcp_tools, container, false);
        toolsContainer = root.findViewById(R.id.tools_container);
        allTools = McpBuiltinTools.createRegistry(requireContext()).getTools();

        if (getActivity() instanceof SettingsActivity activity) {
            activity.setAppBarTitle("工具管理");
            activity.setToolbarSearchEnabled(true, "搜索工具名或说明", this::applyFilter);
        }

        render("");
        return root;
    }

    @Override
    public void onDestroyView() {
        if (getActivity() instanceof SettingsActivity activity) {
            activity.setToolbarSearchEnabled(false, null, null);
            activity.setAppBarTitle("服务与工具");
        }
        super.onDestroyView();
    }

    /** 顶栏搜索回调：按工具名与说明做包含匹配。 */
    private void applyFilter(String query) {
        String normalized = query == null ? "" : query.trim();
        if (normalized.equals(lastQuery)) {
            return;
        }
        lastQuery = normalized;
        render(normalized);
    }

    private void render(String query) {
        if (toolsContainer == null || !isAdded()) {
            return;
        }
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        Context ctx = requireContext();
        LayoutInflater inflater = LayoutInflater.from(ctx);
        toolsContainer.removeAllViews();

        Map<String, List<McpTool>> grouped = new LinkedHashMap<>();
        for (String category : McpToolCatalog.CATEGORY_ORDER) {
            grouped.put(category, new ArrayList<>());
        }
        for (McpTool tool : allTools) {
            if (!q.isEmpty() && !matches(tool, q)) {
                continue;
            }
            String category = McpToolCatalog.categoryOf(tool.getName());
            List<McpTool> list = grouped.get(category);
            if (list == null) {
                list = new ArrayList<>();
                grouped.put(category, list);
            }
            list.add(tool);
        }

        boolean any = false;
        for (Map.Entry<String, List<McpTool>> entry : grouped.entrySet()) {
            if (entry.getValue().isEmpty()) {
                continue;
            }
            any = true;
            View header = inflater.inflate(R.layout.item_mcp_section, toolsContainer, false);
            ((TextView) header.findViewById(R.id.tv_section)).setText(entry.getKey());
            toolsContainer.addView(header);
            for (McpTool tool : entry.getValue()) {
                toolsContainer.addView(createToolRow(inflater, tool));
            }
        }

        if (!any) {
            TextView empty = (TextView) inflater.inflate(R.layout.item_mcp_empty, toolsContainer, false);
            empty.setText(q.isEmpty() ? "暂无工具" : "没有匹配「" + query.trim() + "」的工具");
            toolsContainer.addView(empty);
        }
    }

    private static boolean matches(McpTool tool, String lowerQuery) {
        String name = tool.getName() == null ? "" : tool.getName().toLowerCase(Locale.ROOT);
        if (name.contains(lowerQuery)) {
            return true;
        }
        String description = tool.getDescription() == null ? "" : tool.getDescription();
        return description.toLowerCase(Locale.ROOT).contains(lowerQuery);
    }

    private View createToolRow(LayoutInflater inflater, McpTool tool) {
        Context ctx = requireContext();
        String name = tool.getName();
        View row = inflater.inflate(R.layout.item_mcp_tool, toolsContainer, false);
        ((TextView) row.findViewById(R.id.tv_tool_name)).setText(name);
        ((TextView) row.findViewById(R.id.tv_tool_desc)).setText(tool.getDescription());

        MaterialSwitch switchEnabled = row.findViewById(R.id.switch_enabled);
        MaterialSwitch switchConfirm = row.findViewById(R.id.switch_confirm);

        // 先设初值再挂监听，避免初始化触发写盘
        boolean enabled = McpApprovalStore.isToolEnabled(ctx, name);
        switchEnabled.setChecked(enabled);
        switchConfirm.setChecked(McpApprovalStore.isRequired(ctx, name));
        switchConfirm.setEnabled(enabled);

        switchEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            McpApprovalStore.setToolEnabled(ctx, name, isChecked);
            // 工具被禁用时确认开关没有意义，置灰但不改已保存的值
            switchConfirm.setEnabled(isChecked);
        });
        switchConfirm.setOnCheckedChangeListener((buttonView, isChecked) -> {
            McpApprovalStore.setRequired(ctx, name, isChecked);
            if (isChecked) {
                // 打开确认就顺手把通知权限要了，否则到时候弹不出来
                ensureNotificationPermission();
            }
        });
        return row;
    }

    private void ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        if (McpApprovalManager.canNotify(requireContext()) || permissionRequested) {
            return;
        }
        permissionRequested = true;
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
    }
}
