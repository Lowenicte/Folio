// SPDX-License-Identifier: AGPL-3.0-or-later
package ij;
import java.awt.Font;
/** ImageJ's desktop UI boundary. Its image-processing implementations remain original. */
public final class IJ {
    public static final Font font10=new Font("SansSerif",Font.PLAIN,10);
    public static final Font font12=new Font("SansSerif",Font.PLAIN,12);
    public static final Font font14=new Font("SansSerif",Font.PLAIN,14);
    public static boolean debugMode;
    public static boolean isMacOSX(){return false;}
    public static boolean isWindows(){return false;}
    public static boolean isLinux(){return true;}
    public static void log(String text){org.slf4j.LoggerFactory.getLogger("ImageJ").info(text);}
    public static void showStatus(String text){org.slf4j.LoggerFactory.getLogger("ImageJ").debug(text);}
    public static void showProgress(double value){}
    public static void showProgress(int position,int total){}
    public static void error(String text){throw new IllegalStateException(text);}
    public static void error(String title,String text){throw new IllegalStateException(title+": "+text);}
    public static void setMinAndMax(double min,double max){throw new UnsupportedOperationException("ImageJ desktop image selection");}
}
