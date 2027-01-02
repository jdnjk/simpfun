package cn.jdnjk.simpfun.eula;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import cn.jdnjk.simpfun.api.ApiClient;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * 协议文档读取：本地 assets 优先，远程仅完整拉取成功后才回调。
 */
public final class EulaRepository {

    private static final String TAG = "EulaRepository";
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    public interface FetchCallback {
        void onSuccess(@NonNull String markdown);

        void onFailure(@Nullable String message);
    }

    private EulaRepository() {
    }

    /** 读取 assets 中的本地协议；不存在或读取失败返回 null。 */
    @Nullable
    public static String readLocalAsset(@NonNull Context context, @Nullable String assetName) {
        if (assetName == null || assetName.isEmpty()) {
            return null;
        }
        try (InputStream in = context.getAssets().open(assetName)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int len;
            while ((len = in.read(buffer)) != -1) {
                out.write(buffer, 0, len);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (IOException e) {
            Log.w(TAG, "读取本地协议失败: " + assetName, e);
            return null;
        }
    }

    /**
     * 异步拉取远程 Markdown。仅当 HTTP 成功、响应体完整读取且内容非空时才回调
     * {@link FetchCallback#onSuccess(String)}，所有回调均在主线程执行。
     */
    @NonNull
    public static Call fetchRemote(@NonNull String url, @NonNull FetchCallback callback) {
        Request request = new Request.Builder()
                .url(url)
                .header("Accept", "text/plain, text/markdown, */*")
                .build();
        Call call = ApiClient.getInstance().getClient().newCall(request);
        call.enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                postFailure("网络请求失败: " + e.getMessage());
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                String content = null;
                String error = null;
                try (Response resp = response) {
                    if (!resp.isSuccessful()) {
                        error = "HTTP " + resp.code();
                    } else {
                        ResponseBody body = resp.body();
                        String text = body == null ? null : body.string();
                        if (text == null || text.trim().isEmpty()) {
                            error = "响应内容为空";
                        } else {
                            content = text;
                        }
                    }
                } catch (Exception e) {
                    error = e.getMessage();
                }
                if (content != null) {
                    final String result = content;
                    MAIN_HANDLER.post(() -> callback.onSuccess(result));
                } else {
                    postFailure(error);
                }
            }

            private void postFailure(@Nullable String message) {
                MAIN_HANDLER.post(() -> callback.onFailure(message));
            }
        });
        return call;
    }
}
