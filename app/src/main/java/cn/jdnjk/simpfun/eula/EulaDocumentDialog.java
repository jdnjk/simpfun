package cn.jdnjk.simpfun.eula;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import cn.jdnjk.simpfun.R;
import cn.jdnjk.simpfun.utils.MarkdownRenderer;
import okhttp3.Call;

/**
 * 协议正文查看底部抽屉。
 * <p>
 * 有本地文档的协议立即显示本地内容，远程拉取完整成功后再替换；
 * 没有本地文档的协议（简幻欢用户协议）先转圈加载，失败时按协议配置展示错误提示并支持重试。
 */
public final class EulaDocumentDialog {

    private EulaDocumentDialog() {
    }

    public static void show(@NonNull Activity activity, @NonNull EulaDocument document) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        new Instance(activity, document).show();
    }

    private static final class Instance {

        private final Activity activity;
        private final EulaDocument document;

        private BottomSheetDialog dialog;
        private TextView tvContent;
        private View layoutLoading;
        private View layoutError;
        private TextView tvError;
        private boolean hasContent;
        private Call currentCall;

        Instance(Activity activity, EulaDocument document) {
            this.activity = activity;
            this.document = document;
        }

        void show() {
            View root = LayoutInflater.from(activity).inflate(R.layout.dialog_eula_document, null, false);
            tvContent = root.findViewById(R.id.tvDocContent);
            layoutLoading = root.findViewById(R.id.layoutDocLoading);
            layoutError = root.findViewById(R.id.layoutDocError);
            tvError = root.findViewById(R.id.tvDocError);

            TextView tvTitle = root.findViewById(R.id.tvDocTitle);
            tvTitle.setText(document.getTitle());

            root.findViewById(R.id.btnDocClose).setOnClickListener(v -> {
                if (dialog != null && dialog.isShowing()) {
                    dialog.dismiss();
                }
            });
            root.findViewById(R.id.btnDocRetry).setOnClickListener(v -> {
                showLoading();
                fetch();
            });

            dialog = new BottomSheetDialog(activity, R.style.ThemeOverlay_Simpfun_BottomSheet);
            dialog.setContentView(root);
            dialog.setOnDismissListener(d -> cancelCall());
            dialog.setOnShowListener(d -> {
                dialog.getBehavior().setSkipCollapsed(true);
                dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
            });
            dialog.show();

            String local = EulaRepository.readLocalAsset(activity, document.getLocalAsset());
            if (local != null && !local.trim().isEmpty()) {
                showContent(local);
            } else {
                showLoading();
            }
            fetch();
        }

        private void fetch() {
            cancelCall();
            currentCall = EulaRepository.fetchRemote(document.getRemoteUrl(),
                    new EulaRepository.FetchCallback() {
                        @Override
                        public void onSuccess(@NonNull String markdown) {
                            if (!isActive()) return;
                            showContent(markdown);
                        }

                        @Override
                        public void onFailure(String message) {
                            if (!isActive()) return;
                            if (hasContent) {
                                // 已有本地内容，保持显示本地版本
                                layoutLoading.setVisibility(View.GONE);
                            } else {
                                showError();
                            }
                        }
                    });
        }

        private void showContent(String markdown) {
            hasContent = true;
            layoutLoading.setVisibility(View.GONE);
            layoutError.setVisibility(View.GONE);
            tvContent.setVisibility(View.VISIBLE);
            MarkdownRenderer.getInstance(activity).render(tvContent, markdown);
        }

        private void showLoading() {
            layoutError.setVisibility(View.GONE);
            if (!hasContent) {
                tvContent.setVisibility(View.GONE);
                layoutLoading.setVisibility(View.VISIBLE);
            } else {
                layoutLoading.setVisibility(View.GONE);
            }
        }

        private void showError() {
            layoutLoading.setVisibility(View.GONE);
            tvContent.setVisibility(View.GONE);
            layoutError.setVisibility(View.VISIBLE);
            String message = document.getLoadFailedMessage();
            if (message == null || message.isEmpty()) {
                message = "加载失败，请检查网络环境后重试。";
            }
            tvError.setText(message);
        }

        private boolean isActive() {
            return dialog != null && dialog.isShowing()
                    && !activity.isFinishing() && !activity.isDestroyed();
        }

        private void cancelCall() {
            if (currentCall != null) {
                currentCall.cancel();
                currentCall = null;
            }
        }
    }
}
