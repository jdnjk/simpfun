package cn.jdnjk.simpfun.ui.setting;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.EnumMap;
import java.util.Map;

import cn.jdnjk.simpfun.R;
import cn.jdnjk.simpfun.eula.EulaConsentDialog;
import cn.jdnjk.simpfun.eula.EulaConsentManager;
import cn.jdnjk.simpfun.eula.EulaDocument;
import cn.jdnjk.simpfun.eula.EulaDocumentDialog;
import cn.jdnjk.simpfun.eula.ThirdPartySdk;
import cn.jdnjk.simpfun.ui.auth.AuthActivity;
import com.tencent.bugly.crashreport.CrashReport;

/**
 * 协议与授权设置页：查看各协议当前同意状态、单独开关第三方 SDK、
 * 重新走一遍协议同意流程，或撤销全部同意并退出登录。
 */
public class EulaSettingsFragment extends Fragment {

    private static final String SP_TOKEN = "token";
    private static final String KEY_TOKEN = "token";

    private final Map<EulaDocument, TextView> docSubtitles = new EnumMap<>(EulaDocument.class);
    private final Map<ThirdPartySdk, MaterialSwitch> sdkSwitches = new EnumMap<>(ThirdPartySdk.class);

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.fragment_eula_settings, container, false);

        bindDocRow(root, R.id.card_doc_user_agreement, R.id.row_doc_user_agreement,
                EulaDocument.USER_AGREEMENT);
        bindDocRow(root, R.id.card_doc_software_license, R.id.row_doc_software_license,
                EulaDocument.SOFTWARE_LICENSE);
        bindDocRow(root, R.id.card_doc_sdk_list, R.id.row_doc_sdk_list,
                EulaDocument.SDK_LIST);
        bindDocRow(root, R.id.card_doc_privacy_policy, R.id.row_doc_privacy_policy,
                EulaDocument.PRIVACY_POLICY);

        bindSdkRow(root, R.id.row_sdk_bugly, ThirdPartySdk.BUGLY);
        bindSdkRow(root, R.id.row_sdk_shiply, ThirdPartySdk.SHIPLY);
        bindSdkRow(root, R.id.row_sdk_alipay, ThirdPartySdk.ALIPAY);
        bindSdkRow(root, R.id.row_sdk_azure, ThirdPartySdk.AZURE_TRANSLATOR);

        root.findViewById(R.id.btn_eula_reconsent).setOnClickListener(v ->
                EulaConsentDialog.showManage(requireActivity(), this::refreshState));
        root.findViewById(R.id.btn_eula_revoke).setOnClickListener(v -> confirmRevoke());

        if (getActivity() instanceof SettingsActivity activity) {
            activity.setAppBarTitle("协议与授权");
            activity.setHelpEnabled(false);
            activity.bindToolbarScroll(root.findViewById(R.id.scroll_eula));
        }
        refreshState();
        return root;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (getActivity() instanceof SettingsActivity activity) {
            activity.setAppBarTitle("协议与授权");
            activity.setHelpEnabled(false);
        }
        refreshState();
    }

    @Override
    public void onDestroyView() {
        docSubtitles.clear();
        sdkSwitches.clear();
        if (getActivity() instanceof SettingsActivity activity) {
            activity.unbindToolbarScroll(null);
        }
        super.onDestroyView();
    }

    private void bindDocRow(View root, int cardId, int rowId, EulaDocument doc) {
        View row = root.findViewById(rowId);
        SettingsRowUtils.hideLeadingIcon(row);
        TextView title = row.findViewById(R.id.tv_entry_title);
        TextView subtitle = row.findViewById(R.id.tv_entry_subtitle);
        title.setText(doc.getTitle());
        docSubtitles.put(doc, subtitle);
        root.findViewById(cardId).setOnClickListener(v -> {
            if (getActivity() != null) {
                EulaDocumentDialog.show(requireActivity(), doc);
            }
        });
    }

    private void bindSdkRow(View root, int rowId, ThirdPartySdk sdk) {
        View row = root.findViewById(rowId);
        SettingsRowUtils.hideLeadingIcon(row);
        TextView title = row.findViewById(R.id.tv_entry_title);
        TextView subtitle = row.findViewById(R.id.tv_entry_subtitle);
        MaterialSwitch toggle = row.findViewById(R.id.switch_entry);
        title.setText(sdk.getDisplayName());
        subtitle.setText(sdk.getSummary());
        toggle.setChecked(EulaConsentManager.isSdkEnabled(requireContext(), sdk));
        toggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
            Context context = getContext();
            if (context != null) {
                EulaConsentManager.setSdkEnabled(context, sdk, isChecked);
            }
        });
        sdkSwitches.put(sdk, toggle);
    }

    private void refreshState() {
        Context context = getContext();
        if (context == null) return;
        for (Map.Entry<EulaDocument, TextView> entry : docSubtitles.entrySet()) {
            boolean agreed = EulaConsentManager.isDocumentAgreed(context, entry.getKey());
            entry.getValue().setText((agreed ? "已同意" : "未同意") + " · 点击查看全文");
        }
        for (Map.Entry<ThirdPartySdk, MaterialSwitch> entry : sdkSwitches.entrySet()) {
            boolean enabled = EulaConsentManager.isSdkEnabled(context, entry.getKey());
            MaterialSwitch toggle = entry.getValue();
            if (toggle.isChecked() != enabled) {
                toggle.setChecked(enabled);
            }
        }
    }

    private void confirmRevoke() {
        if (!isAdded()) return;
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("撤销同意")
                .setMessage("撤销后将清除已同意的协议记录、关闭全部第三方 SDK，并退出当前登录。"
                        + "需要重新同意协议并选择 SDK 后才能继续使用本软件。")
                .setNegativeButton("取消", null)
                .setPositiveButton("撤销并退出", (d, which) -> revokeAndExit())
                .show();
    }

    private void revokeAndExit() {
        Context context = getContext();
        if (context == null) return;
        EulaConsentManager.revokeConsent(context);
        try {
            CrashReport.closeBugly();
        } catch (Throwable ignored) {
        }
        // 清除登录令牌，确保再次进入时需要重新同意协议并选择 SDK
        SharedPreferences tokenPrefs = context.getSharedPreferences(SP_TOKEN, Context.MODE_PRIVATE);
        tokenPrefs.edit().remove(KEY_TOKEN).apply();

        Context appContext = context.getApplicationContext();
        Intent intent = new Intent(appContext, AuthActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        appContext.startActivity(intent);
    }
}
