package cn.jdnjk.simpfun.eula;

import android.app.Activity;
import android.os.Build;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import cn.jdnjk.simpfun.R;

/**
 * 首次登录/注册前展示的协议同意与第三方 SDK 授权底部抽屉（MD3）。
 * <p>
 * 两步流程：第一步逐个勾选同意协议（《简幻欢用户协议》与《软件许可及服务协议》必选），
 * 第二步选择启用的第三方 SDK（可全部关闭）。不同意必选协议时会提示并退出应用。
 * 其他页面需要复用同一流程时直接调用 {@link #show(Activity, OnConsentListener)}。
 */
public final class EulaConsentDialog {

    public interface OnConsentListener {
        /** 用户完成全部同意步骤后回调（此时状态已持久化，弹窗已关闭）。 */
        void onConsentCompleted();
    }

    private EulaConsentDialog() {
    }

    public static void show(@NonNull Activity activity, @Nullable OnConsentListener listener) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        new Impl(activity, listener, false).show();
    }

    /**
     * 设置页重新同意/修改授权时使用：沿用已保存的勾选状态，允许取消或下拉关闭，
     * 点“不同意”不再退出应用。
     */
    public static void showManage(@NonNull Activity activity, @Nullable OnConsentListener listener) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        new Impl(activity, listener, true).show();
    }

    private static final class Impl {

        private final Activity activity;
        @Nullable
        private final OnConsentListener listener;
        private final boolean managementMode;
        private final boolean[] docAgreed = new boolean[EulaDocument.values().length];
        private final boolean[] sdkEnabled = new boolean[ThirdPartySdk.values().length];

        private BottomSheetDialog dialog;
        private View stepAgreements;
        private View stepSdk;
        private TextView tvError;
        private int step = 1;

        Impl(Activity activity, @Nullable OnConsentListener listener, boolean managementMode) {
            this.activity = activity;
            this.listener = listener;
            this.managementMode = managementMode;
            for (EulaDocument doc : EulaDocument.values()) {
                docAgreed[doc.ordinal()] = managementMode
                        && EulaConsentManager.isDocumentAgreed(activity, doc);
            }
            for (ThirdPartySdk sdk : ThirdPartySdk.values()) {
                sdkEnabled[sdk.ordinal()] = EulaConsentManager.isSdkEnabled(activity, sdk);
            }
        }

        void show() {
            LayoutInflater inflater = LayoutInflater.from(activity);
            View root = inflater.inflate(R.layout.dialog_eula_consent, null, false);
            stepAgreements = root.findViewById(R.id.eulaStepAgreements);
            stepSdk = root.findViewById(R.id.eulaStepSdk);
            tvError = root.findViewById(R.id.tvEulaError);

            bindAgreementRows(inflater, root.findViewById(R.id.containerDocs));
            bindSdkRows(inflater, root.findViewById(R.id.containerSdks));

            MaterialButton btnDecline = root.findViewById(R.id.btnEulaDecline);
            if (managementMode) {
                btnDecline.setText("取消");
                btnDecline.setOnClickListener(v -> dismiss());
            } else {
                btnDecline.setOnClickListener(v -> confirmExit());
            }
            root.findViewById(R.id.btnEulaContinue).setOnClickListener(v -> onContinueClicked());
            root.findViewById(R.id.btnSdkBack).setOnClickListener(v -> showStep(1));
            root.findViewById(R.id.btnSdkDone).setOnClickListener(v -> onDoneClicked());

            dialog = new BottomSheetDialog(activity, R.style.ThemeOverlay_Simpfun_BottomSheet);
            dialog.setContentView(root);
            dialog.setCancelable(managementMode);
            dialog.setCanceledOnTouchOutside(managementMode);
            dialog.setOnKeyListener((d, keyCode, event) -> {
                if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                    if (step == 2) {
                        showStep(1);
                        return true;
                    }
                    if (!managementMode) {
                        confirmExit();
                        return true;
                    }
                }
                return false;
            });
            dialog.setOnShowListener(d -> {
                BottomSheetBehavior<FrameLayout> behavior = dialog.getBehavior();
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setSkipCollapsed(true);
                // 首次同意时不允许拖拽关闭；设置页重新同意允许下拉关闭
                behavior.setDraggable(managementMode);
                behavior.setHideable(managementMode);
            });
            dialog.show();
            showStep(1);
        }

        private void dismiss() {
            if (dialog != null && dialog.isShowing()) {
                dialog.dismiss();
            }
        }

        private void bindAgreementRows(LayoutInflater inflater, LinearLayout container) {
            for (EulaDocument doc : EulaDocument.values()) {
                View row = inflater.inflate(R.layout.view_eula_doc_row, container, false);
                TextView title = row.findViewById(R.id.tvDocTitle);
                TextView subtitle = row.findViewById(R.id.tvDocSubtitle);
                MaterialCheckBox checkBox = row.findViewById(R.id.cbDocAgree);

                final int index = doc.ordinal();
                title.setText(doc.getDisplayTitle());
                subtitle.setText((doc.isRequired() ? "必选" : "可选") + " · 点击查看全文");
                checkBox.setChecked(docAgreed[index]);
                checkBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
                    docAgreed[index] = isChecked;
                    hideError();
                });
                row.setOnClickListener(v -> EulaDocumentDialog.show(activity, doc));
                container.addView(row);
            }
        }

        private void bindSdkRows(LayoutInflater inflater, LinearLayout container) {
            for (ThirdPartySdk sdk : ThirdPartySdk.values()) {
                View row = inflater.inflate(R.layout.view_eula_sdk_row, container, false);
                TextView name = row.findViewById(R.id.tvSdkName);
                TextView summary = row.findViewById(R.id.tvSdkSummary);
                MaterialSwitch toggle = row.findViewById(R.id.switchSdk);

                final int index = sdk.ordinal();
                name.setText(sdk.getDisplayName());
                summary.setText(sdk.getSummary());
                toggle.setChecked(sdkEnabled[index]);
                toggle.setOnCheckedChangeListener((buttonView, isChecked) -> sdkEnabled[index] = isChecked);
                row.setOnClickListener(v -> toggle.toggle());
                container.addView(row);
            }
        }

        private void onContinueClicked() {
            List<String> missing = new ArrayList<>();
            for (EulaDocument doc : EulaDocument.values()) {
                if (doc.isRequired() && !docAgreed[doc.ordinal()]) {
                    missing.add(doc.getDisplayTitle());
                }
            }
            if (!missing.isEmpty()) {
                tvError.setText("请先同意" + TextUtils.join("和", missing));
                tvError.setVisibility(View.VISIBLE);
                return;
            }
            hideError();
            showStep(2);
        }

        private void onDoneClicked() {
            Map<EulaDocument, Boolean> documents = new EnumMap<>(EulaDocument.class);
            for (EulaDocument doc : EulaDocument.values()) {
                documents.put(doc, docAgreed[doc.ordinal()]);
            }
            Map<ThirdPartySdk, Boolean> sdks = new EnumMap<>(ThirdPartySdk.class);
            for (ThirdPartySdk sdk : ThirdPartySdk.values()) {
                sdks.put(sdk, sdkEnabled[sdk.ordinal()]);
            }
            EulaConsentManager.saveConsent(activity, documents, sdks);
            if (dialog != null && dialog.isShowing()) {
                dialog.dismiss();
            }
            if (listener != null) {
                listener.onConsentCompleted();
            }
        }

        private void showStep(int newStep) {
            step = newStep;
            stepAgreements.setVisibility(newStep == 1 ? View.VISIBLE : View.GONE);
            stepSdk.setVisibility(newStep == 2 ? View.VISIBLE : View.GONE);
        }

        private void hideError() {
            tvError.setVisibility(View.GONE);
        }

        private void confirmExit() {
            if (activity.isFinishing() || activity.isDestroyed()) {
                return;
            }
            new MaterialAlertDialogBuilder(activity)
                    .setTitle("提示")
                    .setMessage("需要同意《简幻欢用户协议》和《软件许可及服务协议》才能使用本软件。\n如不同意，将退出本软件。")
                    .setNegativeButton("重新考虑", null)
                    .setPositiveButton("退出", (d, which) -> exitApp())
                    .show();
        }

        private void exitApp() {
            if (dialog != null && dialog.isShowing()) {
                dialog.dismiss();
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                activity.finishAndRemoveTask();
            } else {
                activity.finishAffinity();
            }
        }
    }
}
