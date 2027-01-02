package cn.jdnjk.simpfun.eula;

import androidx.annotation.Nullable;

/**
 * 需要用户阅读并同意的协议文档。
 * <p>
 * 本地优先：存在 {@link #localAsset} 的文档启动即展示本地内容，
 * 远程内容完整拉取成功后再替换；没有本地资源的文档在远程失败时展示 {@link #loadFailedMessage}。
 */
public enum EulaDocument {

    USER_AGREEMENT(
            "user_agreement",
            "简幻欢用户协议",
            null,
            "https://www.yuque.com/simpfun/sfe/tos/markdown?plain=true&linebreak=false&anchor=false",
            true,
            "无法加载用户协议，请检查网络环境。"),

    SOFTWARE_LICENSE(
            "software_license",
            "软件许可及服务协议",
            "README.md",
            "https://github.com/jdnjk/simpfun/raw/refs/heads/master/eula/README.md",
            true,
            null),

    SDK_LIST(
            "sdk_list",
            "第三方SDK清单",
            "3rdparty.md",
            "https://github.com/jdnjk/simpfun/raw/refs/heads/master/eula/3rdparty.md",
            false,
            null),

    PRIVACY_POLICY(
            "privacy_policy",
            "隐私协议",
            "privacy.md",
            "https://github.com/jdnjk/simpfun/raw/refs/heads/master/eula/privacy.md",
            false,
            null);

    private final String id;
    private final String title;
    @Nullable
    private final String localAsset;
    private final String remoteUrl;
    private final boolean required;
    @Nullable
    private final String loadFailedMessage;

    EulaDocument(String id, String title, @Nullable String localAsset,
                 String remoteUrl, boolean required, @Nullable String loadFailedMessage) {
        this.id = id;
        this.title = title;
        this.localAsset = localAsset;
        this.remoteUrl = remoteUrl;
        this.required = required;
        this.loadFailedMessage = loadFailedMessage;
    }

    public String getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    /** 带书名号的展示名称。 */
    public String getDisplayTitle() {
        return "《" + title + "》";
    }

    @Nullable
    public String getLocalAsset() {
        return localAsset;
    }

    public String getRemoteUrl() {
        return remoteUrl;
    }

    public boolean isRequired() {
        return required;
    }

    /** 远程加载失败且没有本地内容时的提示文案；为空时使用通用文案。 */
    @Nullable
    public String getLoadFailedMessage() {
        return loadFailedMessage;
    }

    public String getPrefKey() {
        return "agree_" + id;
    }
}
