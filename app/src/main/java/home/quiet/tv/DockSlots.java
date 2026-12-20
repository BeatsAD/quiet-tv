package home.quiet.tv;

/** The display limit never truncates the saved Dock order. */
final class DockSlots {
    final int shown,free,folded,restored,limit;
    private final boolean changed;
    DockSlots(int pinned,int limit,int savedLimit){
        this.limit=limit;changed=limit!=savedLimit;
        shown=Math.min(pinned,limit);
        free=limit-shown;
        folded=pinned-shown;
        restored=Math.max(0,shown-Math.min(pinned,savedLimit));
    }
    String summary(boolean chinese){
        return shown+" / "+limit+(folded==0||changed?"":chinese?"  已收起 "+folded+" 个":"  "+folded+" hidden");
    }
    String hint(boolean chinese,boolean editing){
        String restore=restored==0?"":chinese?"将恢复 "+restored+" 个应用":"Will restore "+restored+" apps";
        if(free>0)return restore+(restore.isEmpty()?"":"  ")+(chinese?"还可添加 "+free+" 个应用":free+" slots available");
        if(restored>0||folded==0)return restore;
        return chinese?(editing?"将收起 ":"已收起 ")+folded+" 个应用，可在第二屏使用，增加数量后自动恢复。"
                :folded+(editing?" apps will be hidden.":" apps hidden.")+" Available on the second screen. Increase the count to restore.";
    }
}
