package cn.jdnjk.simpfun.mcp;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import cn.jdnjk.simpfun.R;

/**
 * MCP 工具执行前的通知二次确认。
 *
 * <p>MCP 请求跑在独立的工作线程上，这里用 CountDownLatch 阻塞该线程，
 * 用户点通知上的「允许 / 拒绝」后由 {@link McpApprovalReceiver} 放行。
 * 超时未响应按拒绝处理，避免 AI 客户端一直挂着。
 */
public final class McpApprovalManager {

    public static final String CHANNEL_ID = "mcp_tool_confirm";
    public static final String CHANNEL_NAME = "MCP 工具确认";

    static final String ACTION_APPROVE = "cn.jdnjk.simpfun.mcp.action.APPROVE";
    static final String ACTION_DENY = "cn.jdnjk.simpfun.mcp.action.DENY";
    static final String EXTRA_REQUEST_ID = "extra_request_id";

    private static final int NOTIFICATION_ID_BASE = 0x4D4341; // "MCA"
    private static final long TIMEOUT_MS = 30_000L;

    private static final Map<String, Pending> PENDING = new ConcurrentHashMap<>();
    private static final java.util.concurrent.atomic.AtomicInteger NOTIFICATION_SEQ =
            new java.util.concurrent.atomic.AtomicInteger(0);

    private McpApprovalManager() {
    }

    private static final class Pending {
        final CountDownLatch latch = new CountDownLatch(1);
        volatile boolean approved;
    }

    /** 是否具备发通知的条件（运行时权限 + 通知总开关 + 本通道未被关闭）。 */
    public static boolean canNotify(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            NotificationChannel channel = manager == null ? null : manager.getNotificationChannel(CHANNEL_ID);
            // 用户单独关掉本通道时总开关仍是打开的，这里必须再查一次，否则会白等到超时
            if (channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
                return false;
            }
        }
        return true;
    }

    /** 注册确认通道（幂等）。 */
    public static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || manager.getNotificationChannel(CHANNEL_ID) != null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("AI 调用敏感 MCP 工具前的二次确认");
        channel.enableVibration(true);
        manager.createNotificationChannel(channel);
    }

    /**
     * 弹通知并阻塞等待用户确认。
     *
     * @return {@code null} 表示允许执行；否则返回拒绝或失败原因
     */
    public static String awaitApproval(Context context, String toolName, String summary) {
        Context app = context.getApplicationContext();
        if (!canNotify(app)) {
            return "未授予通知权限，无法弹出确认。请在「设置 → 服务与工具」中允许通知后重试";
        }
        ensureChannel(app);

        String requestId = UUID.randomUUID().toString();
        Pending pending = new Pending();
        PENDING.put(requestId, pending);
        int notificationId = NOTIFICATION_ID_BASE + (NOTIFICATION_SEQ.incrementAndGet() & 0xFFF);

        try {
            showNotification(app, requestId, notificationId, toolName, summary);
            if (!pending.latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                return "等待用户确认超时（" + (TIMEOUT_MS / 1000) + " 秒）";
            }
            return pending.approved ? null : "用户拒绝了该操作";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "等待用户确认被中断";
        } catch (Exception e) {
            // 通知被系统限制（通道被禁、后台限制等）时兜底，不让异常上抛到 MCP 请求层
            return "发送确认通知失败: " + e.getMessage();
        } finally {
            PENDING.remove(requestId);
            NotificationManagerCompat.from(app).cancel(notificationId);
        }
    }

    /** 由广播接收器调用，放行等待中的请求。 */
    static void resolve(String requestId, boolean approved) {
        Pending pending = requestId == null ? null : PENDING.get(requestId);
        if (pending == null) {
            return;
        }
        pending.approved = approved;
        pending.latch.countDown();
    }

    private static void showNotification(Context app, String requestId, int notificationId,
                                         String toolName, String summary) {
        Intent allow = new Intent(app, McpApprovalReceiver.class)
                .setAction(ACTION_APPROVE)
                .putExtra(EXTRA_REQUEST_ID, requestId);
        Intent deny = new Intent(app, McpApprovalReceiver.class)
                .setAction(ACTION_DENY)
                .putExtra(EXTRA_REQUEST_ID, requestId);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent allowIntent = PendingIntent.getBroadcast(app, notificationId * 2, allow, flags);
        PendingIntent denyIntent = PendingIntent.getBroadcast(app, notificationId * 2 + 1, deny, flags);

        String detail = summary == null || summary.isEmpty() ? toolName : summary;
        NotificationCompat.Builder builder = new NotificationCompat.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_ai_assistant)
                .setContentTitle("AI 请求执行 " + toolName)
                .setContentText(detail)
                .setStyle(new NotificationCompat.BigTextStyle()
                        .bigText(detail + "\n\n点「允许」执行，点「拒绝」或忽略则取消（30 秒超时）。"))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .addAction(0, "允许", allowIntent)
                .addAction(0, "拒绝", denyIntent);
        NotificationManagerCompat.from(app).notify(notificationId, builder.build());
    }
}
