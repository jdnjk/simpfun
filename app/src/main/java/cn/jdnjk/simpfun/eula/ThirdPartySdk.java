package cn.jdnjk.simpfun.eula;

public enum ThirdPartySdk {

    BUGLY("bugly", "Bugly SDK", "崩溃日志上报，帮助定位闪退等问题"),
    SHIPLY("shiply", "Shiply 专业版 SDK", "应用内更新与热修复"),
    ALIPAY("alipay", "App 支付宝客户端 SDK", "充值与支付"),
    AZURE_TRANSLATOR("azure_translator", "Azure 文本翻译 SDK", "编辑器文本翻译");

    private final String id;
    private final String displayName;
    private final String summary;

    ThirdPartySdk(String id, String displayName, String summary) {
        this.id = id;
        this.displayName = displayName;
        this.summary = summary;
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getSummary() {
        return summary;
    }

    public String getPrefKey() {
        return "sdk_" + id;
    }
}
