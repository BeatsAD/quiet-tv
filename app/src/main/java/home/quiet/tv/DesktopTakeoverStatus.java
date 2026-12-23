package home.quiet.tv;

import android.content.Context;
import org.json.JSONObject;

/** A read-only presentation of existing routes and user scene evidence, never another saved state. */
final class DesktopTakeoverStatus {
    final String code,title,next;
    private DesktopTakeoverStatus(String code,String title,String next){this.code=code;this.title=title;this.next=next;}
    static DesktopTakeoverStatus read(Context context){
        JSONObject snapshot=DesktopSwitch.get(context).state(),guard=snapshot.optJSONObject("guard"),desktop=snapshot.optJSONObject("mainDesktop");
        if(guard==null)return repair("无法读取桌面设置，请打开桌面管理。");
        String state=guard.optString("state");
        boolean needsRepair=guard.optBoolean("routeReview")||state.equals("review")||state.equals("authorization")||state.equals("disconnected");
        String code=state.equals("paused")?"paused":state.equals("unconfigured")?"unconfigured":needsRepair?"repair":"pending";
        return new DesktopTakeoverStatus(code,snapshot.optString("summary","桌面状态未确认"),desktop==null?guard.optString("reason"):desktop.optString("hint"));
    }
    private static DesktopTakeoverStatus repair(String next){return new DesktopTakeoverStatus("repair","需要修复",next);}
    JSONObject snapshot() throws org.json.JSONException {return new JSONObject().put("code",code).put("title",title).put("next",next).put("evidence","route_and_user_scenes");}
}
