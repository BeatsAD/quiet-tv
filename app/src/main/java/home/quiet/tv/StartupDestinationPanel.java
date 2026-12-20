package home.quiet.tv;

import java.io.IOException;

/** Commit only the startup choice the user saw, even when a test or preparation finishes later. */
final class StartupDestinationPanel {
    private final BootAppStore boot;

    StartupDestinationPanel(BootAppStore boot){this.boot=boot;}

    void enable(String target,String startup)throws IOException{
        synchronized(BootAppStore.class){
            if(!target.equals(boot.watchTarget())||!startup.equals(boot.target()))
                throw new IOException("开机目标已变化，请重新选择");
            boot.hdmiBoot(true);
        }
    }

    boolean savedTestReady(String dismissedPending){
        String pending=boot.pendingTest();
        return !pending.isEmpty()&&pending.equals(boot.watchTarget())&&!pending.equals(dismissedPending);
    }
    private void checkSavedTest(String pending)throws IOException{
        if(!pending.equals(boot.pendingTest())||!pending.equals(boot.watchTarget()))
            throw new IOException("测试目标已变化，请重新测试");
    }

    void confirm(String pending,boolean enableAfterTest,String expectedStartup)throws IOException{
        synchronized(BootAppStore.class){
            checkSavedTest(pending);
            if(enableAfterTest&&!expectedStartup.equals(boot.target()))throw new IOException("开机目标已变化，请重新设置");
            boot.confirmTest(true);
            if(enableAfterTest)boot.hdmiBoot(true);
        }
    }

    void reject(String pending)throws IOException{
        synchronized(BootAppStore.class){
            checkSavedTest(pending);
            boot.confirmTest(false);
        }
    }

    void dispatch(String expectedStartup,String expectedTarget)throws IOException{
        synchronized(BootAppStore.class){
            if(!expectedStartup.equals(boot.target())||boot.tested())throw new IOException("开机设置已变化，请重新设置");
            boot.testDispatched(expectedTarget);
        }
    }
}
