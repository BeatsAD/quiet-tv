package home.quiet.tv;

import org.json.*;

/** One read-only presentation for native settings and the bundled phone client. */
final class DesktopManagementState {
    static JSONObject action(String id,String title,String reason,String explanation,String scope)throws JSONException {
        return new JSONObject().put("id",id).put("title",title).put("enabled",reason.isEmpty())
            .put("reason",reason).put("explanation",explanation).put("scope",scope);
    }
    static String disableProblem(JSONObject e) {
        if(e.optBoolean("externalHelper"))return "当前由独立中转助手接管，请打开原助手查看设置。";
        if(e.optBoolean("disableRetestRequired"))return "此固件停用原桌面仍待复验，请保留原桌面。";
        if(e.optBoolean("dependsOnStock"))return "当前接管依赖原桌面，需要保持启用。";
        if(!e.optBoolean("disableAllowed"))return "尚未确认这台电视能否禁用原桌面，请通过电脑检查。";
        if(!e.optBoolean("canDisable")||!e.optBoolean("canRestorePackage")||!e.optBoolean("canRestoreComponent"))
            return "需要支持禁用及精确恢复的电视管理连接。";
        return "";
    }
    static JSONObject present(JSONObject legacy,JSONObject e,JSONObject runtime,JSONObject record,JSONObject management)throws JSONException {
        JSONObject out=new JSONObject(legacy.toString());
        String phase=out.optString("phase","quiet"),problem=out.optString("problem");
        JSONObject pending=management.optJSONObject("pending");
        boolean operationIncomplete=!"quiet".equals(phase)&&!"stock".equals(phase)
            ||pending!=null&&!"completed".equals(pending.optString("phase"));
        boolean incomplete=runtime.optBoolean("needsReview")||operationIncomplete;
        boolean paused=runtime.optBoolean("paused"),needed=runtime.optBoolean("guardNeeded"),ready=runtime.optBoolean("guardReady");
        boolean own=runtime.optBoolean("homeOwn"),stock=e.optBoolean("stockEnabled");
        boolean privateHomeGuard=runtime.optBoolean("privateHomeGuard");
        boolean showRoute=runtime.has("guardConnected")&&needed&&!paused&&!operationIncomplete
                &&!runtime.optBoolean("proxyPausePending")&&"quiet".equals(phase);
        boolean routeReview=showRoute&&!runtime.optBoolean("routeValid");
        String desktop="unknown";
        if(!incomplete&&!runtime.optBoolean("proxyPausePending")){
            if(own)desktop="quiet";
            else if(ready&&runtime.optBoolean("routeValid"))desktop="quiet";
            else if(paused&&stock&&(e.optBoolean("homeKnown")&&e.optString("home").equals(e.optString("stockHome"))||e.optBoolean("retainedHome")))desktop="original";
            else if(!needed&&stock&&e.optBoolean("homeKnown")&&e.optString("home").equals(e.optString("original")))desktop="original";
            else if(!needed&&runtime.optBoolean("homeKnown"))desktop="other";
        }
        JSONObject repair=!operationIncomplete&&"quiet".equals(phase)&&!paused&&!runtime.optBoolean("proxyPausePending")
                &&!e.optString("original").isEmpty()?runtime.optJSONObject("guardRepair"):null;
        String state,label;
        if(routeReview){
            if(runtime.optBoolean("guardConnected")){state="connected";label="已连接";}
            else if(!runtime.optBoolean("authorized")){state="authorization";label="待电视授权";}
            else{state="disconnected";label="未连接";}
        }else if(incomplete||runtime.optBoolean("proxyPausePending")){
            state="review";
            label=operationIncomplete||runtime.optBoolean("proxyPausePending")?"结果未确认":repair!=null?"需要修复":"无法确认";
        }else if(paused){state="paused";label="已暂停";}
        else if(needed&&ready){state="running";label="运行中";}
        else if(needed&&!runtime.optBoolean("authorized")){state="authorization";label="待电视授权";}
        else if(needed){state="disconnected";label="未连接";}
        else if(own&&privateHomeGuard){state="unconfigured";label="待开启";}
        else if(own){state="direct";label="无需守护";}
        else{state="unconfigured";label="未设置";}
        String desktopLabel="quiet".equals(desktop)?"Quiet TV":"original".equals(desktop)?e.optString("label","电视原桌面"):"other".equals(desktop)?runtime.optString("systemHomeLabel","其他桌面"):"未确认";
        if(desktopLabel.isEmpty())desktopLabel="电视原桌面";
        String hint="quiet".equals(desktop)?"按电视遥控器 HOME 键返回 Quiet TV":"original".equals(desktop)?"按电视遥控器 HOME 键进入电视原桌面":
            "other".equals(desktop)?"当前尚未配置 Quiet TV 桌面，可按需进入系统设置。":runtime.optString("problem");
        if(hint.isEmpty())hint=problem.isEmpty()?"请在电视的系统设置里查看默认桌面。":problem;
        boolean quietUsable=runtime.optBoolean("quietUsable",true);
        boolean originalKnown=!e.optString("original").isEmpty();
        String originalName=originalKnown?e.optString("label"):"";
        String originalStatus=!originalKnown?"无法确认":stock?"已启用":"已禁用";
        JSONArray entries=new JSONArray().put(new JSONObject().put("id","quiet").put("label","Quiet TV").put("enabled",quietUsable)
            .put("detail",quietUsable?"已启用":"不可用"));
        entries.put(new JSONObject().put("id","original").put("label",originalName)
            .put("enabled",stock).put("dependency",e.optBoolean("dependsOnStock")).put("detail",originalStatus));
        JSONArray actions=new JSONArray(),old=out.optJSONArray("actions");
        String primary="";
        if(old!=null&&problem.isEmpty()){
            for(int i=0;i<old.length();i++){
                JSONObject a=new JSONObject(old.getJSONObject(i).toString());String id=a.optString("id");
                a.put("scope","return");if(incomplete&&id.equals("stock"))continue;
                if("quiet".equals(desktop)&&id.equals("stock")||"original".equals(desktop)&&id.equals("quiet")){a.put("scope","primary");primary=id;}
                actions.put(a);
            }
            if((primary.isEmpty()||!enabled(actions,primary))&&("original".equals(desktop)||incomplete))for(int i=0;i<actions.length();i++){
                JSONObject a=actions.getJSONObject(i);if((a.optString("id").equals("quiet-disable")||incomplete&&a.optString("id").equals("quiet"))&&a.optBoolean("enabled")){primary=a.optString("id");a.put("scope","primary");}
            }
        }
        String blocked=incomplete?"上次操作结果未确认，请先查看当前桌面和恢复记录。":problem;
        boolean recheck=routeReview&&runtime.optBoolean("canRecheckRoute")&&runtime.optBoolean("guardConnected")
                &&problem.isEmpty()&&stock&&e.optBoolean("homeKnown")&&e.optString("home").equals(e.optString("original"));
        if(recheck)actions.put(action("guard-recheck","重新核对启动配置","",
                "核对后更新守护记录，保留系统默认桌面和授权。HOME、开机和唤醒需重新验证。","guard"));
        if(needed&&!paused){
            String reason=!blocked.isEmpty()?blocked:runtime.optBoolean("externalHelper")?"请通过原助手管理当前接管。":"";
            actions.put(action("guard-pause","暂停守护",reason,"暂停自动接管，系统默认桌面与个性化设置保留。","guard"));
        }
        JSONObject guardPause=management.optJSONObject("guardPause");
        if(paused&&guardPause!=null&&!"stock".equals(phase)){
            String reason=runtime.optBoolean("externalHelper")?"请先暂停独立中转助手，避免同时接管。":problem;
            JSONObject a=action("guard-resume","恢复守护",reason,"恢复暂停前的守护方案，保持原有启动路线。","original".equals(desktop)?"primary":"guard");
            actions.put(a);if(primary.isEmpty()&&"original".equals(desktop)&&reason.isEmpty())primary="guard-resume";
        }
        String originalProblem=runtime.optBoolean("needsReview")?runtime.optString("problem","无法确认原来的桌面设置。"):!problem.isEmpty()?problem:e.optString("original").isEmpty()?"找不到原桌面记录。":"";
        if(!stock)actions.put(action("original-enable","启用原桌面",!originalProblem.isEmpty()?originalProblem:e.optBoolean("requiresStockDisabled")&&own?"此固件启用原桌面会影响 HOME，请使用启用并切换。":!e.optBoolean("canEnable")||!e.optBoolean("canRestorePackage")||!e.optBoolean("canRestoreComponent")?"需要支持精确恢复的电视管理连接。":"",
            "只启用已记录的电视原桌面，保持主桌面和守护设置。","original"));
        if(stock){
            String reason=!originalProblem.isEmpty()?originalProblem:"quiet".equals(desktop)&&e.optBoolean("dependsOnStock")?disableProblem(e):!own?"请先将 Quiet TV 设为默认桌面。":disableProblem(e);
            actions.put(action("original-disable","禁用原桌面",reason,"仅禁用当前用户的原桌面，保留安装和数据。","original"));
            JSONObject baseline=record==null?null:record.optJSONObject("baseline");
            if("original".equals(desktop)&&"stock".equals(phase)&&baseline!=null){
                reason=!originalProblem.isEmpty()?originalProblem:disableProblem(e.optBoolean("disableRetestRequired")?e:baseline);
                boolean canReturn=false;if(old!=null)for(int i=0;i<old.length();i++)if(old.getJSONObject(i).optString("id").equals("quiet")&&old.getJSONObject(i).optBoolean("enabled"))canReturn=true;
                if(reason.isEmpty()&&!canReturn)reason="切回 Quiet TV 的配置尚未就绪。";
                actions.put(action("quiet-then-disable-original","切回 Quiet TV 后禁用原桌面",reason,"先将 Quiet TV 设为默认桌面，成功后再禁用原桌面。","original"));
            }
        }
        JSONObject verification=runtime.optJSONObject("verification");if(verification==null)verification=new JSONObject();
        String message=pending!=null?pending.optString("message"):out.optString("message");
        // Direct system HOME is identifiable even when guard health needs separate review.
        String currentName=own?"Quiet TV":"unknown".equals(desktop)?"":desktopLabel;
        String currentStatus=currentName.isEmpty()?"无法确认":(own||"quiet".equals(desktop))&&!quietUsable?"不可用":"已启用";
        JSONObject settings=settings(actions,desktop,currentName,currentStatus,originalName,originalStatus,state,label,phase,runtime,problem);
        if(routeReview){
            hint=recheck?"请在管理桌面守护中重新核对启动配置。":"请通过电脑核对原桌面和守护配置。";
            if(recheck)settings.put("recovery","").put("reason","");
            else settings.put("recovery","computer").put("reason",hint);
        }
        settings.put("guardRepair",repair);
        JSONObject first=!incomplete&&"quiet".equals(phase)&&(record==null||"quiet".equals(record.optString("phase")))
                ?runtime.optJSONObject("firstSetup"):null;
        if(first==null&&runtime.has("firstSetup"))settings.remove("guardSetup");
        if(first!=null){
            JSONArray rows=settings.getJSONArray("rows"),choices=first.getJSONArray("choices");
            JSONObject current=rows.getJSONObject(0),original=rows.getJSONObject(1);
            if(first.optBoolean("chooser")){
                current.put("title","系统默认桌面").put("value","尚未设置").put("name","");
                desktopLabel="尚未设置";hint="请选择默认桌面，或确认原桌面后设置守护。";
            }else if(!own&&!first.optString("label").isEmpty()){
                desktopLabel=first.getString("label");hint="可将 Quiet TV 设为默认桌面。";
                current.put("name",desktopLabel).put("value","已启用");
            }
            boolean choose=first.optString("original").isEmpty()&&choices.length()>0;
            if(choose)original.put("value","待确认").put("name",choices.length()==1?choices.getJSONObject(0).getString("label"):"");
            else if(!first.optString("label").isEmpty())original.put("value","已启用").put("name",first.getString("label"));
            settings.put("firstSetup",first).put("guardSetup",runtime.optJSONObject("guardSetup"));
            if(own)hint=privateHomeGuard?"检测到厂商私有主页路由，按 HOME 键可能返回原桌面，请启用桌面守护。":"请验证遥控器 HOME、开机和唤醒。";
            if(!own||choose){
                message="";
                String note=choose&&choices.length()>1?"请先确认电视原桌面。":choices.length()==0?(first.optBoolean("stockDisabled")?"检测到电视原桌面已被禁用，请先恢复原桌面或通过系统选择默认桌面。":"未识别到可恢复的原桌面，请保留现有桌面。"):"";
                settings.put("recovery","computer").put("reason",note);
            }
        }
        // A working relay does not make Quiet TV the system default.
        JSONObject current=settings.getJSONArray("rows").getJSONObject(0);
        if(runtime.has("homeKnown")){
            boolean known=runtime.optBoolean("homeKnown");
            current.put("title","系统默认桌面").put("name",own?"Quiet TV":known?runtime.optString("systemHomeLabel"):"")
                    .put("value",known?"已启用":runtime.optBoolean("chooser")?"尚未设置":"无法确认");
        }
        JSONObject lock=runtime.optJSONObject("lock");
        if(lock!=null){
            settings.put("lock",lock);
            JSONObject original=settings.getJSONArray("rows").getJSONObject(1);
            if(!lock.optString("originalLabel").isEmpty())
                original.put("name",lock.getString("originalLabel")).put("value","已启用");
            JSONObject restore=original.optJSONObject("action");
            if(restore!=null&&restore.optBoolean("enabled")&&"stock".equals(restore.optString("id"))){
                original.remove("action");
                if(lock.optBoolean("active"))restore.put("explanation","解除锁定并暂停守护，恢复已记录的电视原桌面。");
                settings.put("restore",restore);
            }
            if(lock.has("toggle"))settings.getJSONArray("rows").put(setting("lock","锁定为默认桌面",lock.getString("value"),lock.getJSONObject("toggle")).put("name",""));
        }
        JSONObject systemDefault=systemDefault(runtime);
        boolean guardPending=privateHomeGuard&&"unconfigured".equals(state);
        boolean tclBootActive=runtime.optBoolean("tclBootActive");
        if(tclBootActive){
            if("quiet".equals(desktop))hint+="  已改写开机进入，卸载前须先恢复原桌面。";
            JSONObject restoreAction=settings.optJSONObject("restore");
            if(restoreAction!=null){
                String exp=restoreAction.optString("explanation");
                restoreAction.put("explanation",(exp.isEmpty()?"":exp+"  ")+"同时还原开机进入设置。");
            }
        }
        JSONArray overview=new JSONArray().put(systemDefault)
                .put(setting("guard","桌面守护",guardPending?"待开启":"unconfigured".equals(state)?"未开启":label,null)
                        .put("status",guardPending?"pending":"direct".equals(state)?"neutral":state));
        if(showRoute&&(routeReview||!incomplete))overview.put(setting("route","启动配置",routeReview?"待核对":"已匹配",null)
                .put("status",routeReview?"pending":"neutral"));
        String warning=runtime.optString("homeWarning");
        if(!warning.isEmpty()){
            overview.put(setting("home-warning","系统主页",warning,null).put("status","failed"));
            hint=warning;
        }
        if(runtime.has("commonHome")){
            boolean same=own && !runtime.optString("systemHome").isEmpty() && runtime.optString("systemHome").equals(runtime.optString("commonHome"));
            overview.put(setting("common-home","CVTE 主页键",same?"已指向 Quiet TV  待实测":"待核对组合 HOME",null).put("status","pending"));
            if(!same && own)hint+="  组合 HOME 未确认，请检查实体主页键和守护。";
        }
        String startup=runtime.optString("tclPolicyStatus");
        if(!startup.isEmpty())overview.put(setting("tcl-startup","TCL 启动权限",startup,null)
                .put("status","已读回".equals(startup)||"已恢复".equals(startup)?"neutral":"pending"));
        if(tclBootActive)overview.put(setting("tcl-boot","开机进入","已改写  卸载前须先恢复原桌面",null).put("status","direct"));
        if(lock!=null&&lock.optBoolean("active")){
            String value=lock.optString("value");
            String lockStatus="锁定失效".equals(value)?"failed":"等待验证".equals(value)?"pending":"direct";
            if("pending".equals(lockStatus))value=lock.optBoolean("needsCheck")?"待核对":"待重启验证";
            overview.put(setting("lock","桌面锁定",value,null).put("status",lockStatus));
        }
        if(verification.length()>0 && (needed || own)){
            int passed=0;boolean failed=false;
            for(String scene:new String[]{"home","reboot","coldBoot","wake"}){
                String result=verification.optString(scene);
                if("通过".equals(result))passed++;
                if("失败".equals(result))failed=true;
            }
            String value=failed?"有失败  通过 "+passed+"/4":passed==0?"待验证":"已通过 "+passed+"/4";
            overview.put(setting("verification","实机验证",value,null)
                    .put("status",failed?"failed":passed==4?"direct":"pending"));
        }
        settings.put("overview",overview).put("menu",menu(settings,own,state,runtime.optBoolean("guardSupported",true)));
        String summary=own&&privateHomeGuard?"Quiet TV  待开启守护":"direct".equals(state)?"Quiet TV 已设为默认":desktopLabel+"  "+label;
        if(routeReview)summary="守护"+label+"  启动配置待核对";
        return out.put("presentationVersion",2).put("systemDefault",systemDefault)
            .put("mainDesktop",new JSONObject().put("id",desktop).put("label",desktopLabel).put("hint",hint)
                .put("systemHome",runtime.optString("systemHome")).put("source","system_and_route"))
            .put("guard",new JSONObject().put("state",state).put("label",label).put("needed",needed)
                .put("routeReview",routeReview).put("reason",runtime.optString("problem")))
            .put("desktops",entries).put("managementActions",actions).put("primaryAction",primary).put("settings",settings)
            .put("summary",summary).put("mode",desktopLabel).put("verification",verification)
            .put("canVerify",runtime.optBoolean("canVerify")&&!incomplete).put("systemSelection",runtime.optBoolean("systemSelection"))
            .put("operation",pending==null?new JSONObject():pending).put("message",message);
    }
    private static JSONObject systemDefault(JSONObject runtime)throws JSONException{
        boolean own=runtime.optBoolean("homeOwn"),known=own||runtime.optBoolean("homeKnown"),chooser=runtime.optBoolean("chooser");
        String value=own?"Quiet TV":known?runtime.optString("systemHomeLabel"):"";
        if(value.isEmpty())value=known?"其他桌面":chooser?"尚未设置":"无法确认";
        return setting("system-default","系统默认桌面",value,null)
                .put("status",own?"direct":known||chooser?"neutral":"review")
                .put("summary",known?"系统默认桌面  "+value:chooser?"尚未设置默认桌面":"默认桌面未确认");
    }

    private static JSONArray menu(JSONObject settings,boolean own,String guardState,boolean guardSupported)throws JSONException{
        JSONArray rows=settings.getJSONArray("rows");
        JSONObject current=rows.getJSONObject(0),original=rows.getJSONObject(1),guard=rows.getJSONObject(2);
        JSONObject first=settings.optJSONObject("firstSetup"),lock=settings.optJSONObject("lock");
        JSONObject toggle=lock==null?null:lock.optJSONObject("toggle");
        boolean active=lock!=null&&lock.optBoolean("active");
        JSONArray quietActions=new JSONArray(),lockActions=new JSONArray(),originalActions=new JSONArray(),guardActions=new JSONArray();
        addEnabled(originalActions,settings.optJSONObject("restore"));
        addEnabled(guardActions,guard.optJSONObject("action"));
        JSONArray choices=first==null?null:first.optJSONArray("actions");
        JSONObject system=find(choices,"setup-system"),fallback=find(choices,"setup-system-settings");
        boolean hasDefaultAction=fallback!=null||system!=null;
        if(fallback!=null)quietActions.put(retitle(fallback,"打开系统设置"));
        if(system!=null)quietActions.put(retitle(system,fallback==null?"打开系统设置":"打开其他系统选择入口"));
        for(int i=0;choices!=null&&i<choices.length();i++){
            JSONObject action=choices.getJSONObject(i);
            String id=action.getString("id");
            if("setup-connect".equals(id)||"setup-adb".equals(id)){
                if(active)continue;
                quietActions.put(retitle(action,"通过 ADB 设置默认桌面"));
                hasDefaultAction=true;
            }else if(id.startsWith("setup-original-")){
                originalActions.put(action);
                if(guardSupported)guardActions.put(action);
            }
        }
        if(!hasDefaultAction&&lock!=null&&lock.has("default")){
            quietActions.put(lock.getJSONObject("default"));
            hasDefaultAction=true;
        }
        addEnabled(quietActions,current.optJSONObject("action"));
        String recovery=settings.optString("recovery");
        boolean repair=settings.has("guardRepair"),setup=settings.has("guardSetup");
        boolean freshGuard=("unconfigured".equals(guardState)||"direct".equals(guardState))&&(setup||guardActions.length()>0);
        String reason=settings.optString("reason");
        String stock=original.optString("name"),status=original.optString("value");
        if(!"已启用".equals(status)||stock.isEmpty())stock=stock.isEmpty()?status:stock+"  "+status;

        boolean pausedWithoutResume="paused".equals(guardState)&&guardActions.length()==0;
        boolean guardHelp=!freshGuard&&"computer".equals(recovery)
                &&(!reason.isEmpty()||"unconfigured".equals(guardState)||pausedWithoutResume);
        boolean hideDuplicateQuiet=guardHelp&&!"unconfigured".equals(guardState);

        JSONArray result=new JSONArray();
        if(quietActions.length()>0||!own&&!recovery.isEmpty()&&!hideDuplicateQuiet){
            JSONObject quiet=destination("quiet",hasDefaultAction||"system".equals(recovery)?"设为系统默认桌面":"Quiet TV 桌面","",quietActions);
            if(hasDefaultAction||"system".equals(recovery))quiet.put("hint","由电视系统直接打开 Quiet TV");
            if(fallback!=null||system!=null||"system".equals(recovery))
                quiet.put("note","在电视系统选择 Quiet TV，返回后核对结果。");
            if(quietActions.length()==0){
                quiet.put("recovery",recovery);
                if(!reason.isEmpty())quiet.put("note",reason);
            }
            result.put(quiet);
        }
        if(freshGuard||guardActions.length()>0||repair||guardHelp){
            JSONObject guardRow=destination("guard",freshGuard?"启用桌面守护":"管理桌面守护","",guardActions);
            if(freshGuard)guardRow.put("hint",own&&"unconfigured".equals(guardState)?"检测到厂商私有主页，启用后按 HOME 自动返回 Quiet TV":"direct".equals(guardState)?"按 HOME 键仍回原桌面时可启用":"检测到电视原桌面时返回 Quiet TV");
            if(guardHelp){
                String helpNote=pausedWithoutResume&&reason.isEmpty()
                        ?"桌面守护已暂停，请通过电脑恢复或重新配置。"
                        :"running".equals(guardState)?"后台恢复  "+reason:reason;
                guardRow.put("recovery","computer").put("note",helpNote);
            }
            result.put(guardRow);
        }
        if(active||own&&toggle!=null){
            addEnabled(lockActions,lock.optJSONObject("reapply"));
            addEnabled(lockActions,lock.optJSONObject("verify"));
            addEnabled(lockActions,toggle);
            if(active&&("锁定失效".equals(lock.optString("value"))||lock.optBoolean("needsCheck")))
                addEnabled(lockActions,retitle(lock.getJSONObject("check"),"检查与恢复锁定"));
            if(active)result.put(destination("lock","管理桌面锁定","",lockActions).put("note",lock.optString("reason")));
            else result.put(setting("lock","开启桌面锁定","",toggle).put("hint","默认选择被清除时尝试恢复"));
        }
        boolean stockHelp=original.has("action")&&!"system".equals(recovery)&&!recovery.isEmpty();
        if(originalActions.length()>0||stockHelp)
            result.put(destination("original","电视原桌面",stock,originalActions)
                    .put("recovery",stockHelp?recovery:"").put("note",stockHelp?reason:""));
        return result;
    }
    private static JSONObject retitle(JSONObject action,String title)throws JSONException{
        return new JSONObject(action.toString()).put("title",title);
    }
    private static void addEnabled(JSONArray list,JSONObject action)throws JSONException{
        if(action!=null&&action.optBoolean("enabled"))list.put(action);
    }
    private static JSONObject destination(String id,String title,String value,JSONArray choices)throws JSONException{
        return setting(id,title,value,null).put("options",choices);
    }
    private static JSONObject settings(JSONArray actions,String desktop,String currentName,String currentStatus,
                                       String originalName,String originalStatus,String guardState,String guardLabel,
                                       String phase,JSONObject runtime,String problem)throws JSONException {
        boolean quietCurrent="quiet".equals(desktop),originalCurrent="original".equals(desktop);
        JSONObject toOriginal=quietCurrent?find(actions,"stock"):null;
        JSONObject toQuiet=!quietCurrent&&(originalCurrent||!"quiet".equals(phase))?find(actions,"quiet"):null;
        JSONObject restoreDisabled=find(actions,"quiet-disable");
        if(toQuiet!=null&&restoreDisabled!=null&&(restoreDisabled.optBoolean("enabled")||!toQuiet.optBoolean("enabled"))){
            toQuiet=restoreDisabled;
        }
        JSONObject guard=find(actions,"guard-recheck");
        if(guard==null)guard=find(actions,"guard-resume");
        if(guard==null)guard=find(actions,"guard-pause");

        JSONArray rows=new JSONArray()
                .put(setting("current","当前桌面",currentStatus,toQuiet).put("name",currentName))
                .put(setting("original","电视原桌面",originalStatus,toOriginal).put("name",originalName))
                .put(setting("guard","桌面守护",guardLabel,guard));

        String recovery="",reason="";
        JSONObject target=quietCurrent?toOriginal:toQuiet;
        boolean setup="quiet".equals(phase)&&"unconfigured".equals(guardState)&&!runtime.optBoolean("configured");
        JSONObject localSetup=setup?runtime.optJSONObject("guardSetup"):null;
        if(setup&&runtime.optBoolean("systemSelection")&&(localSetup==null||!localSetup.optBoolean("preferGuard")))recovery="system";
        else if(target!=null&&!target.optBoolean("enabled")){
            reason=target.optString("reason");
            recovery=target.optBoolean("requiresManagement")&&!runtime.optBoolean("managementConnected")?"authorize":"computer";
        }else if("review".equals(guardState)||"authorization".equals(guardState)||"disconnected".equals(guardState)
                ||target==null&&!(originalCurrent&&guard!=null&&guard.optBoolean("enabled"))
                ||guard!=null&&!guard.optBoolean("enabled")){
            recovery="computer";
            reason=problem.isEmpty()?runtime.optString("problem"):problem;
            if(reason.isEmpty()&&guard!=null)reason=guard.optString("reason");
        }
        if(localSetup!=null)reason="";
        if(!setup&&"running".equals(guardState)&&!runtime.optString("problem").isEmpty()){
            recovery="computer";
            reason=runtime.optString("problem");
        }
        if(DesktopRoutes.CONFIGURATION_CHANGED.equals(reason))reason="";
        return new JSONObject().put("rows",rows).put("recovery",recovery).put("reason",reason).put("guardSetup",localSetup);
    }
    private static JSONObject setting(String id,String title,String value,JSONObject action)throws JSONException {
        JSONObject row=new JSONObject().put("id",id).put("title",title).put("value",value);
        if(action!=null)row.put("action",action);
        return row;
    }
    private static JSONObject find(JSONArray actions,String id) {
        for(int i=0;actions!=null&&i<actions.length();i++){
            JSONObject action=actions.optJSONObject(i);
            if(action!=null&&id.equals(action.optString("id")))return action;
        }
        return null;
    }
    private static boolean enabled(JSONArray actions,String id){
        JSONObject action=find(actions,id);
        return action!=null&&action.optBoolean("enabled");
    }
    private DesktopManagementState(){}
}
