package cn.jdnjk.simpfun.utils;

import android.app.Activity;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.PopupMenu;
import android.widget.Toast;

import cn.jdnjk.simpfun.BuildConfig;
import cn.jdnjk.simpfun.R;
import cn.jdnjk.simpfun.api.ApiClient;
import cn.jdnjk.simpfun.eula.EulaConsentManager;
import cn.jdnjk.simpfun.eula.ThirdPartySdk;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.rosemoe.sora.event.PublishSearchResultEvent;
import io.github.rosemoe.sora.widget.CodeEditor;
import io.github.rosemoe.sora.widget.EditorSearcher;
import okhttp3.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.jspecify.annotations.NonNull;

public class EditorMenuHandler {

    public interface WordWrapChangeListener {
        void onWordWrapChanged(boolean enabled);
    }

    private final Activity activity;
    private final CodeEditor codeEditor;
    private final String localPath;
    private final WordWrapChangeListener wordWrapChangeListener;
    private Charset currentEncoding = StandardCharsets.UTF_8;
    private boolean wordWrapEnabled;
    private static final String MS_TRANSLATOR_REGION = "global";
    private static final String EDGE_TRANSLATE_URL =
            "https://edge.microsoft.com/translate/translatetext?from=en&to=zh-Hans&isEnterpriseClient=false";
    private static final String AZURE_TRANSLATE_URL =
            "https://api.cognitive.microsofttranslator.com/translate?api-version=3.0&to=zh-Hans";
    /** Edge 翻译最多尝试次数：首次请求 + 3 次重试 */
    private static final int EDGE_MAX_ATTEMPTS = 4;
    private static final long EDGE_RETRY_DELAY_MS = 1000L;
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    public EditorMenuHandler(Activity activity, CodeEditor codeEditor, String localPath, boolean wordWrapEnabled,
            WordWrapChangeListener wordWrapChangeListener) {
        this.activity = activity;
        this.codeEditor = codeEditor;
        this.localPath = localPath;
        this.wordWrapEnabled = wordWrapEnabled;
        this.wordWrapChangeListener = wordWrapChangeListener;
    }

    public void showMenu(View anchor) {
        PopupMenu popup = new PopupMenu(activity, anchor);
        popup.getMenuInflater().inflate(R.menu.editor_menu, popup.getMenu());
        tintMenuIcons(popup.getMenu());
        android.view.MenuItem wordWrapItem = popup.getMenu().findItem(R.id.action_wordwrap);
        if (wordWrapItem != null) {
            wordWrapItem.setChecked(wordWrapEnabled);
        }

        // 强制显示图标
        try {
            java.lang.reflect.Field field = popup.getClass().getDeclaredField("mPopup");
            field.setAccessible(true);
            Object menuPopupHelper = field.get(popup);
            Class<?> classPopupHelper = null;
            if (menuPopupHelper != null) {
                classPopupHelper = Class.forName(menuPopupHelper.getClass().getName());
            }
            java.lang.reflect.Method setForceShowIcon = null;
            if (classPopupHelper != null) {
                setForceShowIcon = classPopupHelper.getMethod("setForceShowIcon", boolean.class);
            }
            setForceShowIcon.invoke(menuPopupHelper, true);
        } catch (Exception e) {
            e.printStackTrace();
        }

        popup.setOnMenuItemClickListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.action_save_as) {
                handleSaveAs();
                return true;
            } else if (itemId == R.id.action_reload) {
                handleReload(currentEncoding);
                return true;
            } else if (itemId == R.id.action_reload_encoding) {
                showEncodingDialog(true);
                return true;
            } else if (itemId == R.id.action_save_encoding) {
                showEncodingDialog(false);
                return true;
            } else if (itemId == R.id.action_newline) {
                showNewlineDialog();
                return true;
            } else if (itemId == R.id.action_search) {
                showSearchDialog();
                return true;
            } else if (itemId == R.id.action_syntax) {
                 showSyntaxDialog();
                return true;
            } else if (itemId == R.id.action_wordwrap) {
                boolean checked = !item.isChecked();
                item.setChecked(checked);
                wordWrapEnabled = checked;
                codeEditor.setWordwrap(checked);
                if (wordWrapChangeListener != null) {
                    wordWrapChangeListener.onWordWrapChanged(checked);
                }
                return true;
            } else if (itemId == R.id.action_translate) {
                handleTranslateComments();
                return true;
            }
            return false;
        });

        popup.show();
    }

    private void tintMenuIcons(android.view.Menu menu) {
        int color = resolveThemeColor(com.google.android.material.R.attr.colorOnSurfaceVariant);
        for (int i = 0; i < menu.size(); i++) {
            android.view.MenuItem item = menu.getItem(i);
            android.graphics.drawable.Drawable icon = item.getIcon();
            if (icon != null) {
                androidx.core.view.MenuItemCompat.setIconTintList(item,
                        android.content.res.ColorStateList.valueOf(color));
            }
            if (item.hasSubMenu()) {
                tintMenuIcons(item.getSubMenu());
            }
        }
    }

    private int resolveThemeColor(int attr) {
        android.util.TypedValue value = new android.util.TypedValue();
        activity.getTheme().resolveAttribute(attr, value, true);
        return value.data;
    }

    private void handleSaveAs() {
        if (activity instanceof cn.jdnjk.simpfun.FileEditorActivity) {
            ((cn.jdnjk.simpfun.FileEditorActivity) activity).launchSaveAs();
        } else {
             Toast.makeText(activity, "不支持此操作", Toast.LENGTH_SHORT).show();
        }
    }

    private void handleReload(Charset encoding) {
        if (localPath == null) return;
        File file = new File(localPath);
        if (!file.exists()) {
            Toast.makeText(activity, "文件不存在", Toast.LENGTH_SHORT).show();
            return;
        }

        new Thread(() -> {
            String text;
            try {
                byte[] data = readAllBytes(file);
                text = new String(data, encoding);
            } catch (IOException e) {
                final String message = e.getMessage();
                postToUi(() -> Toast.makeText(activity, "读取失败: " + message, Toast.LENGTH_SHORT).show());
                return;
            }
            final String loaded = text;
            postToUi(() -> {
                codeEditor.setText(loaded);
                currentEncoding = encoding;
                Toast.makeText(activity, "已重新加载 (" + encoding.displayName() + ")", Toast.LENGTH_SHORT).show();
            });
        }, "editor-reload").start();
    }

    private void postToUi(Runnable action) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        activity.runOnUiThread(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            action.run();
        });
    }

    private static byte[] readAllBytes(File file) throws IOException {
        try (FileInputStream fis = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(1024, (int) Math.min(file.length(), Integer.MAX_VALUE)));
            byte[] chunk = new byte[8192];
            int read;
            while ((read = fis.read(chunk)) != -1) {
                out.write(chunk, 0, read);
            }
            return out.toByteArray();
        }
    }

    private void showEncodingDialog(boolean isReload) {
        String[] encodings = {"UTF-8", "GBK", "GB2312", "ISO-8859-1", "US-ASCII", "UTF-16"};
        new MaterialAlertDialogBuilder(activity)
                .setTitle(isReload ? "选择编码以重新加载" : "选择保存编码")
                .setItems(encodings, (dialog, which) -> {
                    Charset charset;
                    try {
                        charset = Charset.forName(encodings[which]);
                    } catch (Exception e) {
                        charset = StandardCharsets.UTF_8;
                    }
                    if (isReload) {
                        handleReload(charset);
                    } else {
                        currentEncoding = charset;
                        Toast.makeText(activity, "保存编码已设为: " + charset.displayName(), Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private void showNewlineDialog() {
        String[] newlines = {"LF (Unix/Linux/macOS)", "CRLF (Windows)"};
        new MaterialAlertDialogBuilder(activity)
            .setTitle("换行符设置")
            .setItems(newlines, (dialog, which) -> {
                String text = codeEditor.getText().toString();
                String newText;
                if (which == 0) { // LF
                    newText = text.replace("\r\n", "\n").replace("\r", "\n");
                } else { // CRLF
                    newText = text.replace("\r\n", "\n").replace("\n", "\r\n");
                }
                codeEditor.setText(newText);
                Toast.makeText(activity, "换行符已替换", Toast.LENGTH_SHORT).show();
            })
            .show();
    }

    private void showSyntaxDialog() {
        List<TextMateLanguageRegistry.Language> languages;
        try {
            languages = TextMateLanguageRegistry.getLanguages(activity);
        } catch (Exception e) {
            Toast.makeText(activity, "读取语言列表失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            return;
        }

        List<String> names = new ArrayList<>();
        for (TextMateLanguageRegistry.Language lang : languages) {
            names.add(lang.name);
        }
        java.util.Collections.sort(names);

        String[] displayNames = new String[names.size() + 1];
        displayNames[0] = "自动检测";
        for (int i = 0; i < names.size(); i++) {
            displayNames[i + 1] = names.get(i);
        }

        new MaterialAlertDialogBuilder(activity)
                .setTitle("选择语法")
                .setItems(displayNames, (dialog, which) -> {
                    if (activity instanceof cn.jdnjk.simpfun.FileEditorActivity) {
                        if (which == 0) {
                            ((cn.jdnjk.simpfun.FileEditorActivity) activity).applyLanguageAuto();
                            return;
                        }
                        String scope = null;
                        for (TextMateLanguageRegistry.Language lang : languages) {
                            if (lang.name.equals(displayNames[which])) {
                                scope = lang.scopeName;
                                break;
                            }
                        }
                        ((cn.jdnjk.simpfun.FileEditorActivity) activity).setLanguage(scope);
                    }
                })
                .show();
    }

    private void showSearchDialog() {
        if (activity.findViewById(R.id.editor_search_panel) != null) {
            View searchPanel = activity.findViewById(R.id.editor_search_panel);
            searchPanel.setVisibility(View.VISIBLE);

            searchPanel.findViewById(R.id.layout_replace);
            final android.widget.EditText etSearch = searchPanel.findViewById(R.id.et_search_text);
            final android.widget.EditText etReplace = searchPanel.findViewById(R.id.et_replace_text);
            final android.widget.TextView tvResult = searchPanel.findViewById(R.id.tv_search_result);

            android.widget.CheckBox cbCase = searchPanel.findViewById(R.id.cb_case_sensitive);
            android.widget.CheckBox cbWord = searchPanel.findViewById(R.id.cb_whole_word);
            android.widget.CheckBox cbRegex = searchPanel.findViewById(R.id.cb_regex);

            searchPanel.findViewById(R.id.btn_close_search).setOnClickListener(v -> searchPanel.setVisibility(View.GONE));

            Runnable doSearch = () -> {
                String query = etSearch.getText().toString();
                if (query.isEmpty()) {
                    codeEditor.getSearcher().stopSearch();
                    tvResult.setText("0/0");
                    return;
                }
                try {
                    EditorSearcher.SearchOptions options = new EditorSearcher.SearchOptions(
                        cbRegex.isChecked(),
                        cbWord.isChecked()
                    );
                    codeEditor.getSearcher().search(query, options);
                } catch (Exception e) {
                    // Ignore
                }
            };

            etSearch.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                public void onTextChanged(CharSequence s, int start, int before, int count) {}
                public void afterTextChanged(android.text.Editable s) { doSearch.run(); }
            });

            // Case sensitivity not supported by reference logic (regex, wholeWord) unless it's handled differently.
            // Leaving cbCase inert or remove it? Keeping it but it won't affect search unless search options change.
            cbCase.setOnCheckedChangeListener((pkg, v) -> doSearch.run());
            cbWord.setOnCheckedChangeListener((pkg, v) -> doSearch.run());
            cbRegex.setOnCheckedChangeListener((pkg, v) -> {
                if (cbRegex.isChecked()) {
                    // Regex and whole word usually exclusive or whole word not relevant in regex mode
                    // Reference MainActivity.kt:205 disables whole word if regex is checked.
                    cbWord.setChecked(false);
                }
                doSearch.run();
            });
            // Also if Word checked, unchecked Regex logic?
            cbWord.setOnCheckedChangeListener((pkg, v) -> {
                if (cbWord.isChecked()) {
                    cbRegex.setChecked(false);
                }
                doSearch.run();
            });

            // Subscribe to search events to update result count
            codeEditor.subscribeEvent(PublishSearchResultEvent.class, (event, unsubscribe) -> {
                if (searchPanel.getVisibility() != View.VISIBLE) return;
                EditorSearcher searcher = codeEditor.getSearcher();
                if (searcher.hasQuery()) {
                    int idx = searcher.getCurrentMatchedPositionIndex();
                    int count = searcher.getMatchedPositionCount();
                    String text;
                    if (count == 0) {
                        text = "0/0";
                    } else {
                        text = (idx + 1) + "/" + count;
                    }
                    tvResult.setText(text);
                } else {
                    tvResult.setText("0/0");
                }
            });

            searchPanel.findViewById(R.id.btn_prev).setOnClickListener(v -> {
                String query = etSearch.getText().toString();
                if (query.isEmpty()) return;
                try {
                    codeEditor.getSearcher().gotoPrevious();
                } catch (Exception ignored) {}
            });

            searchPanel.findViewById(R.id.btn_next).setOnClickListener(v -> {
                String query = etSearch.getText().toString();
                if (query.isEmpty()) return;
                try {
                    codeEditor.getSearcher().gotoNext();
                } catch (Exception ignored) {}
            });

            searchPanel.findViewById(R.id.btn_replace).setOnClickListener(v -> {
                try {
                    if (!etSearch.getText().toString().isEmpty()) {
                        codeEditor.getSearcher().replaceCurrentMatch(etReplace.getText().toString());
                    }
                } catch (Exception e) {
                    Toast.makeText(activity, "替换失败", Toast.LENGTH_SHORT).show();
                }
            });

            searchPanel.findViewById(R.id.btn_replace_all).setOnClickListener(v -> {
               try {
                   if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                       if (!etSearch.getText().isEmpty()) {
                           codeEditor.getSearcher().replaceAll(etReplace.getText().toString());
                       }
                   }
               } catch (Exception e) {
                   Toast.makeText(activity, "替换全部失败", Toast.LENGTH_SHORT).show();
               }
            });

            return;
        }

        final android.widget.EditText input = new android.widget.EditText(activity);
        input.setHint("输入搜索内容");

        new MaterialAlertDialogBuilder(activity)
                .setTitle("搜索")
                .setView(input) // 简单起见，不自定义Layout
                .setPositiveButton("搜索", (dialog, which) -> {
                    String query = input.getText().toString();
                    if (!query.isEmpty()) {
                        try {
                            // 搜索选项: 不区分大小写(true), 非正则(false) - 根据版本可能参数不同
                            // 假设 SearchOptions(boolean ignoreCase, boolean regex)
                            EditorSearcher.SearchOptions options = new EditorSearcher.SearchOptions(true, false);
                            codeEditor.getSearcher().search(query, options);
                        } catch (Exception e) {
                            // 如果 API 不匹配，回退提示
                            Toast.makeText(activity, "搜索API不兼容或错误", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void handleTranslateComments() {
        String content = codeEditor.getText().toString();
        // 简单正则匹配 Java/C++ 风格注释 (//... 和 /*...*/) 以及 Python/Shell 风格 (#...)
        // 注意：这可能误匹配字符串中的内容
        String regex = "(//.*?$)|(/\\*[\\s\\S]*?\\*/)|(#.*?$)";
        Pattern pattern = Pattern.compile(regex, Pattern.MULTILINE);
        Matcher matcher = pattern.matcher(content);

        List<String> commentsToTranslate = new ArrayList<>();
        List<Integer> starts = new ArrayList<>();
        List<Integer> ends = new ArrayList<>();

        while (matcher.find()) {
            String comment = matcher.group();
            // 过滤掉纯符号的注释，减少翻译量
            if (comment.replaceAll("[/*#\\s]", "").isEmpty()) continue;
            // 跳过 shebang 行 (#!/bin/bash 等)
            if (comment.matches("#!.*")) continue;

            commentsToTranslate.add(comment);
            starts.add(matcher.start());
            ends.add(matcher.end());
        }

        if (commentsToTranslate.isEmpty()) {
            Toast.makeText(activity, "未找到可翻译的注释", Toast.LENGTH_SHORT).show();
            return;
        }

        Toast.makeText(activity, "正在翻译 " + commentsToTranslate.size() + " 条注释...", Toast.LENGTH_SHORT).show();

        translateBatch(commentsToTranslate, new TranslationCallback() {
            @Override
            public void onSuccess(List<String> translations) {
                // 构建新的文本（回调在工作线程，主线程只负责 setText）
                StringBuilder newContent = new StringBuilder(content);
                // 倒序替换，防止索引偏移
                for (int i = commentsToTranslate.size() - 1; i >= 0; i--) {
                    String translatedText = i < translations.size() ? translations.get(i) : null;
                    if (translatedText == null) continue;
                    String original = commentsToTranslate.get(i);
                    String replacement = restoreCommentFormat(original, translatedText);
                    newContent.replace(starts.get(i), ends.get(i), replacement);
                }

                final String translated = newContent.toString();
                postToUi(() -> {
                    codeEditor.setText(translated);
                    Toast.makeText(activity, "翻译完成", Toast.LENGTH_SHORT).show();
                });
            }

            @Override
            public void onFailure(String message) {
                postToUi(() -> Toast.makeText(activity, "翻译请求失败: " + message, Toast.LENGTH_SHORT).show());
            }
        });
    }

    private interface TranslationCallback {
        void onSuccess(List<String> translations);
        void onFailure(String message);
    }

    private String restoreCommentFormat(String original, String translated) {
        if (original.startsWith("//")) {
            return "// " + translated;
        } else if (original.startsWith("#")) {
            return "# " + translated;
        } else if (original.startsWith("/*")) {
            return "/* " + translated + " */";
        }
        return translated;
    }

    private void translateBatch(List<String> texts, TranslationCallback callback) {
        OkHttpClient client = ApiClient.getInstance().getClient()
                .newBuilder()
                .readTimeout(60, TimeUnit.SECONDS)
                .build();
        MediaType JSON = MediaType.get("application/json; charset=utf-8");

        // Edge 翻译接口：请求体为纯文本 JSON 数组，无需密钥
        JSONArray jsonBody = new JSONArray();
        for (String text : texts) {
            jsonBody.put(stripCommentMarkers(text));
        }

        Request request = new Request.Builder()
                .url(EDGE_TRANSLATE_URL)
                .post(RequestBody.create(jsonBody.toString(), JSON))
                .build();

        translateViaEdge(client, request, texts, callback, 1);
    }

    /**
     * 调用 Edge 翻译接口；失败时最多重试 3 次（共 4 次尝试），仍失败才回退到 Azure。
     *
     * @param attempt 当前是第几次尝试，从 1 开始
     */
    private void translateViaEdge(OkHttpClient client, Request request, List<String> texts,
                                  TranslationCallback callback, int attempt) {
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                retryEdgeOrFallback(client, request, texts, callback, attempt, e.getMessage());
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                List<String> parsed = null;
                String error = null;
                boolean nonRetryable = false;
                try (Response resp = response) {
                    if (resp.isSuccessful()) {
                        ResponseBody responseBody = resp.body();
                        String respBody = responseBody == null ? "" : responseBody.string();
                        parsed = parseTranslations(new JSONArray(respBody), texts.size());
                    } else {
                        int code = resp.code();
                        error = "翻译API错误: " + code;
                        nonRetryable = !shouldRetryEdge(code);
                    }
                } catch (Exception e) {
                    error = "解析翻译结果失败";
                }
                if (parsed != null) {
                    callback.onSuccess(parsed);
                } else if (nonRetryable) {
                    translateViaAzure(client, texts, callback, error);
                } else {
                    retryEdgeOrFallback(client, request, texts, callback, attempt, error);
                }
            }
        });
    }

    /** 仅对可恢复错误重试：超时、限流与 5xx。 */
    private static boolean shouldRetryEdge(int code) {
        return code == 408 || code == 429 || code >= 500;
    }

    private void retryEdgeOrFallback(OkHttpClient client, Request request, List<String> texts,
                                     TranslationCallback callback, int attempt, String error) {
        if (attempt < EDGE_MAX_ATTEMPTS) {
            long delay = EDGE_RETRY_DELAY_MS * attempt;
            MAIN_HANDLER.postDelayed(
                    () -> translateViaEdge(client, request, texts, callback, attempt + 1), delay);
        } else {
            translateViaAzure(client, texts, callback, error);
        }
    }

    /** 回退到 Azure Translator（需要配置 mst_ID），保证 Edge 接口不可用时仍可翻译。 */
    private void translateViaAzure(OkHttpClient client, List<String> texts,
                                   TranslationCallback callback, String edgeError) {
        if (!EulaConsentManager.isSdkEnabled(activity, ThirdPartySdk.AZURE_TRANSLATOR)) {
            callback.onFailure(edgeError == null ? "翻译服务不可用" : edgeError);
            return;
        }
        if (BuildConfig.mst_ID == null || BuildConfig.mst_ID.isEmpty()) {
            callback.onFailure(edgeError == null ? "翻译服务不可用" : edgeError);
            return;
        }
        MediaType JSON = MediaType.get("application/json; charset=utf-8");
        JSONArray jsonBody = new JSONArray();
        for (String text : texts) {
            JSONObject obj = new JSONObject();
            try {
                obj.put("Text", stripCommentMarkers(text));
            } catch (Exception ignored) {}
            jsonBody.put(obj);
        }

        RequestBody body = RequestBody.create(jsonBody.toString(), JSON);
        Request request = new Request.Builder()
                .url(AZURE_TRANSLATE_URL)
                .post(body)
                .addHeader("Ocp-Apim-Subscription-Key", BuildConfig.mst_ID)
                .addHeader("Content-Type", "application/json")
                .addHeader("Ocp-Apim-Subscription-Region", MS_TRANSLATOR_REGION)
                .build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                callback.onFailure(e.getMessage() == null ? edgeError : e.getMessage());
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                try (Response resp = response) {
                    if (!resp.isSuccessful()) {
                        callback.onFailure("翻译API错误: " + resp.code());
                        return;
                    }
                    ResponseBody responseBody = resp.body();
                    String respBody = responseBody == null ? "" : responseBody.string();
                    callback.onSuccess(parseTranslations(new JSONArray(respBody), texts.size()));
                } catch (Exception e) {
                    callback.onFailure("解析翻译结果失败");
                }
            }
        });
    }

    /** 解析 [{translations:[{text:"..."}]}] 格式的返回结果。 */
    private static List<String> parseTranslations(JSONArray jsonArray, int expected) throws Exception {
        if (jsonArray.length() != expected) {
            throw new IOException("翻译结果数量不匹配");
        }
        List<String> result = new ArrayList<>(expected);
        for (int i = 0; i < expected; i++) {
            JSONObject item = jsonArray.getJSONObject(i);
            JSONArray translations = item.getJSONArray("translations");
            result.add(translations.length() > 0
                    ? translations.getJSONObject(0).getString("text") : null);
        }
        return result;
    }

    private static String stripCommentMarkers(String text) {
        return text.replaceAll("^//\\s*|^/\\*\\s*|^#\\s*|\\s*\\*/$", "");
    }
}
