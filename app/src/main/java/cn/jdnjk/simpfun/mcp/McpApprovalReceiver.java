package cn.jdnjk.simpfun.mcp;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 接收确认通知上的「允许 / 拒绝」点击。
 */
public class McpApprovalReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        String action = intent.getAction();
        String requestId = intent.getStringExtra(McpApprovalManager.EXTRA_REQUEST_ID);
        if (action == null || requestId == null) {
            return;
        }
        McpApprovalManager.resolve(requestId, McpApprovalManager.ACTION_APPROVE.equals(action));
    }
}
