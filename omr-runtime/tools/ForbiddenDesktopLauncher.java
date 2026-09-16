// SPDX-License-Identifier: AGPL-3.0-or-later
import java.net.*;
import java.nio.file.*;
import java.util.*;
/** Prevents the desktop JVM from accidentally satisfying APIs missing on Android. */
public final class ForbiddenDesktopLauncher {
    public static void main(String[] args) throws Throwable {
        URL[] urls=Arrays.stream(args[0].split(java.util.regex.Pattern.quote(java.io.File.pathSeparator)))
            .map(s->{try{return Path.of(s).toUri().toURL();}catch(Exception e){throw new RuntimeException(e);}}).toArray(URL[]::new);
        try(URLClassLoader loader=new URLClassLoader(urls,ClassLoader.getPlatformClassLoader()) {
            @Override protected Class<?> loadClass(String name,boolean resolve) throws ClassNotFoundException {
                if(name.startsWith("java.awt.")||name.startsWith("javax.swing.")||name.startsWith("java.beans.")
                        ||name.startsWith("javax.imageio.")||name.startsWith("sun.awt.")||name.startsWith("sun.font."))
                    throw new ClassNotFoundException("Desktop API forbidden in native OMR: "+name);
                return super.loadClass(name,resolve);
            }
        }) {
            Thread.currentThread().setContextClassLoader(loader);
            try { loader.loadClass(args[1]).getMethod("main",String[].class).invoke(null,(Object)Arrays.copyOfRange(args,2,args.length)); }
            catch(java.lang.reflect.InvocationTargetException error){throw error.getCause();}
        }
    }
}
