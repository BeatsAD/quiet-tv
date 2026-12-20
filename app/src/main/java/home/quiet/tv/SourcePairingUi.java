package home.quiet.tv;

import android.view.Gravity;
import android.widget.Button;
import org.json.JSONObject;
import java.util.LinkedHashMap;
import java.util.List;

/** Presentation rules for the source search grid. SourceToolsSheet owns the pairing session. */
final class SourcePairingUi {
    static final int SOURCE_COLUMNS=3;
    private SourcePairingUi(){}

    static LinkedHashMap<String,SourceSearch.Candidate> group(SourcePairing pairing,String savedHdmi,HdmiTarget saved){
        LinkedHashMap<String,SourceSearch.Candidate> groups=new LinkedHashMap<>();
        for(SourceSearch.Candidate item:pairing.candidates())if(item.canSetDefault(!savedHdmi.isEmpty())){
            if(!groups.containsKey(item.key)||saved!=null&&saved.matches(item.target))groups.put(item.key,item);
        }
        return groups;
    }

    static void style(ManagementUi ui,Button card,SourceSearch.Candidate item,HdmiTarget saved,boolean enabled){
        boolean current=saved!=null&&saved.matches(item.target);
        String status=current?"当前默认":item.connection==0?"已连接":item.connection==1?"待机":item.connection==2?"未连接":"";
        card.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,13.92f*ui.unit);
        card.setGravity(Gravity.CENTER);
        int horizontal=ui.px(9.6f*.75f),vertical=ui.px(6.4f*.75f);
        card.setPadding(horizontal,vertical,horizontal,vertical);
        card.setSingleLine(false);
        card.setMaxLines(status.isEmpty()?1:2);
        card.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if(!status.isEmpty()){
            android.text.SpannableString label=new android.text.SpannableString(item.label+"\n"+status);
            label.setSpan(new android.text.style.RelativeSizeSpan(.8f),item.label.length()+1,label.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            card.setText(label);
            card.setContentDescription(item.label+"  "+status);
        }
        card.setBackgroundDrawable(new SettingsFocusDrawable(ui.unit,14.4f,UiPalette.CONTROL,false,current?UiPalette.EDGE_STRONG:UiPalette.EDGE).outlineOnFocus());
        card.setEnabled(enabled);card.setFocusableInTouchMode(enabled);card.setFocusable(enabled);
    }

    static String emptySourceHint(JSONObject channels){
        if(channels!=null)for(String key:new String[]{"standard","vendor","panels"}){
            JSONObject item=channels.optJSONObject(key);
            if(item!=null&&"RESTRICTED".equals(item.optString("state")))
                return "系统限制第三方访问信号源，可使用遥控器信号源键，或在诊断与反馈中辅助识别";
        }
        return "当前固件未开放可用信号源接口，可使用遥控器信号源键，或在诊断与反馈中辅助识别";
    }
    static void wireSourceGrid(Button close,List<Button> cards,Button diagnosticsButton,Button retry){
        if(cards.isEmpty()){
            if(retry!=null){
                close.setNextFocusDownId(retry.getId());retry.setNextFocusUpId(close.getId());
                if(diagnosticsButton!=null){
                    diagnosticsButton.setNextFocusUpId(close.getId());
                    diagnosticsButton.setNextFocusRightId(retry.getId());
                    retry.setNextFocusLeftId(diagnosticsButton.getId());
                }
            }
            return;
        }
        int last=cards.size()-1;
        close.setNextFocusDownId(cards.get(0).getId());
        if(retry!=null)retry.setNextFocusUpId(cards.get(last).getId());
        for(int i=0;i<=last;i++){
            Button card=cards.get(i);
            int rowStart=i-i%SOURCE_COLUMNS;
            int rowEnd=Math.min(rowStart+SOURCE_COLUMNS-1,last);
            card.setNextFocusLeftId(cards.get(Math.max(rowStart,i-1)).getId());
            card.setNextFocusRightId(cards.get(Math.min(rowEnd,i+1)).getId());
            card.setNextFocusUpId(i<SOURCE_COLUMNS?close.getId():cards.get(i-SOURCE_COLUMNS).getId());
            card.setNextFocusDownId(rowEnd<last?cards.get(Math.min(last,i+SOURCE_COLUMNS)).getId():retry==null?card.getId():retry.getId());
        }
    }
}
