package home.quiet.tv;

import java.io.*;
import java.util.zip.*;

/** Fixed export files only; no device files, media, databases or arbitrary cache paths. */
final class DiagnosticBundle {
    static final long MAX_BYTES=16L*1024*1024;
    static File create(File text,File structured)throws IOException{return create(text,structured,new File(text.getParentFile(),"diagnostic-export.zip"));}
    static File create(File text,File structured,File result)throws IOException{
        long total=0;
        try(ZipOutputStream output=new ZipOutputStream(new FileOutputStream(result))){
            File[] files={text,structured};String[] names={"diagnostics.txt","diagnostics.json"};
            for(int i=0;i<files.length;i++){
                File file=files[i];if(!file.isFile()||(total+=file.length())>MAX_BYTES)throw new IOException("Diagnostic bundle exceeds limit");
                output.putNextEntry(new ZipEntry(names[i]));
                try(InputStream input=new FileInputStream(file)){
                    byte[] buffer=new byte[8192];
                    long bytes=0;
                    int n;
                    while((n=input.read(buffer))!=-1){
                        if((bytes+=n)>MAX_BYTES)throw new IOException("Diagnostic file exceeds limit");
                        output.write(buffer,0,n);
                    }
                }
                output.closeEntry();
            }
        }
        if(result.length()>MAX_BYTES)throw new IOException("Diagnostic bundle exceeds limit");return result;
    }
    private DiagnosticBundle(){}
}
