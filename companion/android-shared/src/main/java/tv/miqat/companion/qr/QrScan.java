package tv.miqat.companion.qr;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.common.HybridBinarizer;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/** Reads a QR code from a camera luminance plane the way Miqat Phone scans it. */
public final class QrScan {
    public static MultiFormatReader reader() {
        MultiFormatReader reader=new MultiFormatReader();Map<DecodeHintType,Object> hints=new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.POSSIBLE_FORMATS,Collections.singletonList(BarcodeFormat.QR_CODE));hints.put(DecodeHintType.TRY_HARDER,Boolean.TRUE);reader.setHints(hints);return reader;
    }

    public static String decode(MultiFormatReader reader,byte[] bytes,int width,int height) {
        if(bytes==null||width<=0||height<=0||width>1920||height>1920||width*height>1920*1080||bytes.length<width*height*3/2)return null;
        byte[] plane=bytes;int w=width,h=height;
        for(int turn=0;turn<4;turn++) {
            try{return reader.decodeWithState(new BinaryBitmap(new HybridBinarizer(new PlanarYUVLuminanceSource(plane,w,h,0,0,w,h,false)))).getText();}
            catch(ReaderException notFound){if(turn==3)return null;}finally{reader.reset();}
            // Preview orientation does not rotate camera bytes; retry the luminance plane without changing its buffer.
            byte[] rotated=new byte[w*h];for(int y=0;y<h;y++)for(int x=0;x<w;x++)rotated[(w-1-x)*h+y]=plane[y*w+x];
            plane=rotated;int previous=w;w=h;h=previous;
        }
        return null;
    }

    private QrScan() {}
}
