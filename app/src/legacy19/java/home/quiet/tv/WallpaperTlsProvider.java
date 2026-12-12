package home.quiet.tv;

import java.security.*;
import javax.net.ssl.*;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.jsse.provider.BouncyCastleJsseProvider;

/** Pure Java TLS and certificate validation, independent of the API14-19 crypto engine. */
final class WallpaperTlsProvider {
    private static volatile Provider cachedProvider;
    private static Provider provider(){
        Provider current=cachedProvider;
        if(current!=null)return current;
        synchronized(WallpaperTlsProvider.class){
            if(cachedProvider==null)cachedProvider=new BouncyCastleJsseProvider(new BouncyCastleProvider());
            return cachedProvider;
        }
    }
    static SSLSocketFactory socketFactory(KeyStore roots) throws GeneralSecurityException {
        Provider provider=provider();
        TrustManagerFactory trust=TrustManagerFactory.getInstance("PKIX",provider);trust.init(roots);
        SSLContext context=SSLContext.getInstance("TLS",provider);context.init(null,trust.getTrustManagers(),new SecureRandom());
        return context.getSocketFactory();
    }
}
