package home.quiet.tv;

import java.io.*;
import java.security.*;
import javax.net.ssl.*;

/** Adds the bundled ISRG root to cached platform roots for this client's connections only. */
final class WeatherTls {
    static SSLSocketFactory socketFactory(InputStream root) throws IOException {
        try{
            KeyStore roots=UpdateTls.mergedRoots(new String[]{"isrg-root-x1"},root);
            if(android.os.Build.VERSION.SDK_INT<16)return WallpaperTlsProvider.socketFactory(roots);
            TrustManagerFactory combined=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            combined.init(roots);
            SSLContext tls=SSLContext.getInstance("TLS");tls.init(null,combined.getTrustManagers(),null);
            return tls.getSocketFactory();
        }catch(GeneralSecurityException e){throw new IOException("Weather certificate initialization failed",e);}
    }
}
