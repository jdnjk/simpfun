package cn.jdnjk.simpfun.ui.setting;

import android.animation.ValueAnimator;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.Fragment;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.R.attr;
import cn.jdnjk.simpfun.R;
import cn.jdnjk.simpfun.SWebView;
import cn.jdnjk.simpfun.ui.troubleshoot.TroubleshootActivity;
import cn.jdnjk.simpfun.utils.ThemeUtils;

public class SettingsActivity extends AppCompatActivity {
    public static final String TUTORIAL_DOCUMENTATION_URL = "https://next.simpdoc.top/docs/web";
    public static final String QQ_GROUP_HELP_URL = "https://next.simpdoc.top/docs/web/qq_group";
    private static final int DEBUG_TAP_THRESHOLD = 5;
    private static final long DEBUG_TAP_WINDOW_MS = 1000L;
    private static final String DEFAULT_TITLE = "设置";
    private int debugTapCount = 0;
    private final Handler debugTapHandler = new Handler(Looper.getMainLooper());
    private final Runnable resetTapRunnable = () -> debugTapCount = 0;
    private MaterialToolbar toolbar;
    private MenuItem helpMenuItem;
    private MenuItem searchMenuItem;
    private View searchBar;
    private EditText etSearch;
    private boolean searchMode;
    private String searchHint = "搜索";
    private CharSequence titleBeforeSearch;
    private ToolbarSearchListener searchListener;
    private ValueAnimator toolbarBgAnimator;
    private int toolbarBgColor;
    private int toolbarScrollTriggerPx;
    /** 顶栏问号当前打开的目标。子页面可覆盖（如 QQ 绑定页指向加群文档），离开后复原。 */
    private String helpUrl = TUTORIAL_DOCUMENTATION_URL;

    /** 顶栏搜索回调，查询词变化时触发（空串表示清空）。 */
    public interface ToolbarSearchListener {
        void onSearchQuery(String query);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeUtils.applySavedTheme(this);
        super.onCreate(savedInstanceState);
        ThemeUtils.applyEdgeToEdge(this);

        setContentView(R.layout.activity_settings);

        toolbar = findViewById(R.id.toolbar);
        toolbarBgColor = resolveColor(attr.colorSurface, android.R.color.white);
        toolbar.setBackgroundColor(toolbarBgColor);
        float density = getResources().getDisplayMetrics().density;
        toolbarScrollTriggerPx = (int) (24 * density);
        toolbar.setNavigationOnClickListener(v -> onBackPressed());
        toolbar.setTitle(DEFAULT_TITLE);
        toolbar.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.action_settings_help) {
                openTutorialDocumentation();
                return true;
            }
            if (id == R.id.action_settings_search) {
                enterSearchMode();
                return true;
            }
            if (id == R.id.action_add_action) {
                Fragment f = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
                if (f instanceof QuickCommandEditorFragment) {
                    ((QuickCommandEditorFragment) f).addAction();
                }
                return true;
            }
            return false;
        });
        toolbar.setOnClickListener(v -> {
            debugTapCount++;
            debugTapHandler.removeCallbacks(resetTapRunnable);
            debugTapHandler.postDelayed(resetTapRunnable, DEBUG_TAP_WINDOW_MS);
            if (debugTapCount >= DEBUG_TAP_THRESHOLD) {
                debugTapHandler.removeCallbacks(resetTapRunnable);
                debugTapCount = 0;
                openDebugPage();
            }
        });

        if (savedInstanceState == null) {
            getSupportFragmentManager()
                    .beginTransaction()
                    .add(R.id.fragment_container, new SettingsFragment())
                    .commit();
        }

        setupToolbarSearch();
    }

    // ---------- 顶栏搜索 ----------

    /**
     * 子页面开启顶栏搜索：显示搜索图标，点击后顶栏整条变为搜索框。
     *
     * @param enabled  true 显示搜索图标；false 隐藏并退出搜索状态
     * @param hint     搜索框占位文案
     * @param listener 查询词回调，传 null 表示不再接收
     */
    public void setToolbarSearchEnabled(boolean enabled, String hint, ToolbarSearchListener listener) {
        if (toolbar == null) {
            return;
        }
        if (hint != null) {
            searchHint = hint;
        }
        searchListener = enabled ? listener : null;
        if (searchMenuItem == null) {
            searchMenuItem = toolbar.getMenu().findItem(R.id.action_settings_search);
        }
        if (searchMenuItem != null) {
            searchMenuItem.setVisible(enabled);
        }
        if (!enabled) {
            exitSearchMode(false);
        }
    }

    private void setupToolbarSearch() {
        searchBar = findViewById(R.id.toolbar_search);
        etSearch = findViewById(R.id.et_toolbar_search);
        if (searchBar == null || etSearch == null) {
            return;
        }
        searchMenuItem = toolbar.getMenu().findItem(R.id.action_settings_search);

        View back = findViewById(R.id.btn_search_back);
        if (back != null) {
            back.setOnClickListener(v -> exitSearchMode(true));
        }
        View clear = findViewById(R.id.btn_search_clear);
        if (clear != null) {
            clear.setOnClickListener(v -> etSearch.setText(""));
        }
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (searchMode && searchListener != null) {
                    searchListener.onSearchQuery(s == null ? "" : s.toString());
                }
            }
        });
        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard(etSearch);
                return true;
            }
            return false;
        });
    }

    private void enterSearchMode() {
        if (searchMode || searchBar == null || etSearch == null) {
            return;
        }
        searchMode = true;
        titleBeforeSearch = toolbar.getTitle();
        toolbar.setTitle("");
        if (helpMenuItem != null) {
            helpMenuItem.setVisible(false);
        }
        if (searchMenuItem != null) {
            searchMenuItem.setVisible(false);
        }
        etSearch.setHint(searchHint);
        etSearch.setText("");
        searchBar.setVisibility(View.VISIBLE);
        etSearch.requestFocus();
        showKeyboard(etSearch);
        if (searchListener != null) {
            searchListener.onSearchQuery("");
        }
    }

    private void exitSearchMode(boolean notifyListener) {
        if (!searchMode || searchBar == null) {
            return;
        }
        searchMode = false;
        searchBar.setVisibility(View.GONE);
        if (etSearch != null) {
            etSearch.setText("");
            etSearch.clearFocus();
            hideKeyboard(etSearch);
        }
        toolbar.setTitle(titleBeforeSearch == null ? DEFAULT_TITLE : titleBeforeSearch);
        if (helpMenuItem != null) {
            helpMenuItem.setVisible(true);
        }
        if (searchMenuItem != null) {
            searchMenuItem.setVisible(searchListener != null);
        }
        if (notifyListener && searchListener != null) {
            searchListener.onSearchQuery("");
        }
    }

    private void showKeyboard(View view) {
        if (view == null) {
            return;
        }
        view.postDelayed(() -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT);
            }
        }, 80);
    }

    private void hideKeyboard(View view) {
        if (view == null) {
            return;
        }
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
    }

    /**
     * 子页面滑动进入（从右侧推入），返回时反向播放（滑回右侧）。
     */
    public void navigateTo(Fragment fragment, String tag) {
        getSupportFragmentManager()
                .beginTransaction()
                .setCustomAnimations(R.anim.slide_in_right, R.anim.slide_out_left,
                        R.anim.slide_in_left, R.anim.slide_out_right)
                .replace(R.id.fragment_container, fragment)
                .addToBackStack(tag)
                .commit();
    }

    /**
     * 顶栏随内容滚动从 surface 过渡到 surfaceContainer（M3 顶栏标准行为）。
     */
    public void bindToolbarScroll(NestedScrollView scrollView) {
        if (toolbar == null || scrollView == null) return;
        scrollView.setOnScrollChangeListener((NestedScrollView v, int scrollX, int scrollY,
                                              int oldScrollX, int oldScrollY) ->
                applyToolbarScrollFraction(scrollView));
        applyToolbarScrollFraction(scrollView);
    }

    public void unbindToolbarScroll(NestedScrollView scrollView) {
        if (scrollView != null) {
            scrollView.setOnScrollChangeListener(
                    (androidx.core.widget.NestedScrollView.OnScrollChangeListener) null);
        }
        applyToolbarColorFraction(0f);
    }

    private void applyToolbarScrollFraction(NestedScrollView scrollView) {
        float fraction = Math.min(1f, Math.max(0f,
                scrollView.getScrollY() / (float) toolbarScrollTriggerPx));
        applyToolbarColorFraction(fraction);
    }

    private void applyToolbarColorFraction(float fraction) {
        int surface = resolveColor(attr.colorSurface, android.R.color.white);
        int surfaceContainer = resolveColor(attr.colorSurfaceContainer, android.R.color.white);
        int target = blendArgb(surface, surfaceContainer, fraction);
        if (target == toolbarBgColor) return;
        if (toolbarBgAnimator != null && toolbarBgAnimator.isRunning()) {
            toolbarBgAnimator.cancel();
        }
        toolbarBgAnimator = ValueAnimator.ofArgb(toolbarBgColor, target);
        toolbarBgAnimator.setDuration(120);
        toolbarBgAnimator.addUpdateListener(a -> {
            toolbarBgColor = (int) a.getAnimatedValue();
            toolbar.setBackgroundColor(toolbarBgColor);
        });
        toolbarBgAnimator.start();
    }

    private int resolveColor(int attrRes, int fallback) {
        android.util.TypedValue tv = new android.util.TypedValue();
        if (getTheme().resolveAttribute(attrRes, tv, true)) {
            int res = tv.resourceId != 0 ? tv.resourceId : tv.data;
            return getColor(res);
        }
        return getColor(fallback);
    }

    private static int blendArgb(int c1, int c2, float fraction) {
        int a = Math.round(Color.alpha(c1) * (1 - fraction) + Color.alpha(c2) * fraction);
        int r = Math.round(Color.red(c1) * (1 - fraction) + Color.red(c2) * fraction);
        int g = Math.round(Color.green(c1) * (1 - fraction) + Color.green(c2) * fraction);
        int b = Math.round(Color.blue(c1) * (1 - fraction) + Color.blue(c2) * fraction);
        return Color.argb(a, r, g, b);
    }

    /** 子页面按需显示/隐藏顶栏问号按钮。 */
    public void setHelpEnabled(boolean enabled) {
        if (toolbar == null) return;
        if (helpMenuItem == null) {
            helpMenuItem = toolbar.getMenu().findItem(R.id.action_settings_help);
        }
        if (helpMenuItem != null) helpMenuItem.setVisible(enabled);
    }

    /**
     * 子 Fragment 在 toolbar 上显示"添加动作" + 按钮，隐藏问号。
     */
    public void showAddActionToolbarButton() {
        if (toolbar == null) return;
        Menu menu = toolbar.getMenu();
        helpMenuItem = menu.findItem(R.id.action_settings_help);
        if (helpMenuItem != null) helpMenuItem.setVisible(false);
        menu.add(Menu.NONE, R.id.action_add_action, 0, "添加动作")
                .setIcon(R.drawable.ic_add_24)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
    }

    /**
     * 恢复默认问号按钮，移除 + 按钮。
     */
    public void restoreToolbarButtons() {
        if (toolbar == null) return;
        Menu menu = toolbar.getMenu();
        MenuItem add = menu.findItem(R.id.action_add_action);
        if (add != null) menu.removeItem(R.id.action_add_action);
        if (helpMenuItem != null) helpMenuItem.setVisible(true);
    }

    /**
     * 子页面覆盖顶栏问号打开的链接（如 QQ 绑定页指向加群文档）。
     * 页面 onDestroyView 时应调 {@link #restoreDefaultHelpUrl()} 复原。
     */
    public void overrideHelpUrl(String url) {
        helpUrl = (url == null || url.trim().isEmpty()) ? TUTORIAL_DOCUMENTATION_URL : url;
    }

    /** 复原顶栏问号到默认教程链接。 */
    public void restoreDefaultHelpUrl() {
        helpUrl = TUTORIAL_DOCUMENTATION_URL;
    }

    private void openTutorialDocumentation() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(helpUrl)));
        } catch (Exception e) {
            openTutorialDocumentationInWebView();
        }
    }

    private void openTutorialDocumentationInWebView() {
        try {
            Intent intent = new Intent(this, SWebView.class);
            intent.putExtra("url", helpUrl);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开教程文档", Toast.LENGTH_SHORT).show();
        }
    }

    private void openDebugPage() {
        Fragment debugFragment = new DebugFragment();
        getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.fragment_container, debugFragment)
                .addToBackStack("debug")
                .commit();
    }

    public void openTroubleshootPage() {
        startActivity(new Intent(this, TroubleshootActivity.class));
    }

    /**
     * 子 Fragment 复用的动态标题。
     */
    public void setAppBarTitle(String title) {
        if (toolbar != null) toolbar.setTitle(title);
    }

    @Override
    public void onBackPressed() {
        // 搜索态下返回键先收起搜索，而不是直接退出页面
        if (searchMode) {
            exitSearchMode(true);
            return;
        }
        Fragment top = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
        if (top instanceof QuickCommandEditorFragment) {
            // 编辑页有未保存改动时弹窗询问，而非直接返回
            if (((QuickCommandEditorFragment) top).handleBackPress()) {
                return;
            }
        }
        if (getSupportFragmentManager().getBackStackEntryCount() > 0) {
            getSupportFragmentManager().popBackStack();
        } else {
            // 设置首页返回个人中心：反向播放进入时的滑动过渡
            finish();
            overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
        }
    }
}
