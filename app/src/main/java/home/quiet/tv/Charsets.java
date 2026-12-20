package home.quiet.tv;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;

/** Charset constants available before Android's API19 StandardCharsets class. */
final class Charsets {
    static final Charset UTF_8=Charset.forName("UTF-8");
    static final Charset US_ASCII=Charset.forName("US-ASCII");
    private Charsets(){}

    /** Read a bundled UTF-8 text asset. The caller owns the input stream. */
    static String readUtf8(InputStream input)throws IOException{
        try(ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buffer=new byte[4096];
            for(int n;(n=input.read(buffer))!=-1;)out.write(buffer,0,n);
            return out.toString("UTF-8");
        }
    }
}
