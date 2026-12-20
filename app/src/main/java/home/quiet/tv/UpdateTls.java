package home.quiet.tv;

import android.content.Context;
import android.os.Build;
import java.io.*;
import java.security.*;
import java.security.cert.*;
import javax.net.ssl.*;

/**
 * API 14-25 connection-local TLS 1.2 factory merging platform CA roots with bundled DigiCert / ISRG roots.
 * Boundaries: never mutates {@link HttpsURLConnection} global defaults or system security providers;
 * on API &lt; 19 wraps the factory with {@link UpdateTlsSocketFactory}.
 */
public final class UpdateTls {
    private static final Object ROOT_LOCK=new Object();
    private static volatile X509Certificate[] cachedSystemRoots;
    private static volatile SSLSocketFactory cachedDefault;

    private UpdateTls(){}

    public static SSLSocketFactory create(Context context)throws IOException{
        SSLSocketFactory existing=cachedDefault;
        if(existing!=null)return existing;
        synchronized(UpdateTls.class){
            if(cachedDefault!=null)return cachedDefault;
            try(InputStream digicert=context.getAssets().open("certificates/digicert-global-root-g2.pem");
                InputStream isrg=context.getAssets().open("certificates/isrg-root-x1.pem")){
                cachedDefault=socketFactory(digicert,isrg);
                return cachedDefault;
            }
        }
    }

    static SSLSocketFactory socketFactory(InputStream... bundled)throws IOException{
        return socketFactory(Build.VERSION.SDK_INT,bundled);
    }

    static SSLSocketFactory socketFactory(int sdk,InputStream... bundled)throws IOException{
        try{
            KeyStore roots=mergedRoots(null,bundled);
            SSLSocketFactory factory=new Tls12SocketFactory(WallpaperTlsProvider.socketFactory(roots));
            return sdk<19?new UpdateTlsSocketFactory(factory):factory;
        }catch(GeneralSecurityException e){throw new IOException("Update TLS initialization failed",e);}
    }

    /** Returns a fresh {@link KeyStore} populated with cached platform roots plus bundled X.509 streams. */
    static KeyStore mergedRoots(String[] aliases,InputStream... bundled)throws GeneralSecurityException,IOException{
        X509Certificate[] system=systemRoots();
        KeyStore roots=KeyStore.getInstance(KeyStore.getDefaultType());
        roots.load(null,null);
        int index=0;
        for(X509Certificate certificate:system)roots.setCertificateEntry("system-"+index++,certificate);
        CertificateFactory x509=CertificateFactory.getInstance("X.509");
        for(int i=0;i<bundled.length;i++){
            String alias=aliases!=null&&i<aliases.length&&aliases[i]!=null?aliases[i]:"bundled-"+index++;
            roots.setCertificateEntry(alias,x509.generateCertificate(bundled[i]));
        }
        return roots;
    }

    private static X509Certificate[] systemRoots()throws GeneralSecurityException{
        X509Certificate[] cached=cachedSystemRoots;
        if(cached!=null)return cached;
        synchronized(ROOT_LOCK){
            if(cachedSystemRoots!=null)return cachedSystemRoots;
            TrustManagerFactory platform=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            platform.init((KeyStore)null);
            java.util.ArrayList<X509Certificate> list=new java.util.ArrayList<>(160);
            for(TrustManager manager:platform.getTrustManagers())if(manager instanceof X509TrustManager){
                X509Certificate[] issuers=((X509TrustManager)manager).getAcceptedIssuers();
                if(issuers!=null)java.util.Collections.addAll(list,issuers);
            }
            cachedSystemRoots=list.toArray(new X509Certificate[0]);
            return cachedSystemRoots;
        }
    }
}
