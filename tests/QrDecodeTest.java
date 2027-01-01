// Host decode test for the pairing QR exactly as firmware renders it:
// short payload addr|pin, ECC-M, 4-module quiet zone, integer scaling
// into a 140px box on a 240x240 white field, black modules.
// Uses ZXing core (same decoder family as the companion app).
import com.google.zxing.*;
import com.google.zxing.common.*;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.util.*;

public class QrDecodeTest {
  public static void main(String[] args) throws Exception {
    String payload = "AA:BB:CC:DD:EE:FF|123456";
    Map<EncodeHintType,Object> hints = new EnumMap<>(EncodeHintType.class);
    hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
    hints.put(EncodeHintType.MARGIN, 0);
    BitMatrix m = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0, hints);
    int modules = m.getWidth();
    int quiet = 4, maxPx = 140;
    int scale = maxPx / (modules + 2 * quiet);
    int total = (modules + 2 * quiet) * scale;
    if (scale < 3) throw new AssertionError("module scale too small: " + scale);
    int W = 240, H = 240;
    int[] px = new int[W * H];
    Arrays.fill(px, 0xFFFFFF);
    int x0 = 120 - total / 2, y0 = 90 - total / 2;
    for (int y = 0; y < modules; y++)
      for (int x = 0; x < modules; x++)
        if (m.get(x, y))
          for (int dy = 0; dy < scale; dy++)
            for (int dx = 0; dx < scale; dx++)
              px[(y0 + (y + quiet) * scale + dy) * W + x0 + (x + quiet) * scale + dx] = 0x000000;
    LuminanceSource src = new RGBLuminanceSource(W, H, px);
    Result r = new MultiFormatReader().decode(
        new BinaryBitmap(new HybridBinarizer(src)));
    if (!payload.equals(r.getText()))
      throw new AssertionError("decoded mismatch: " + r.getText());
    System.out.println("QrDecodeTest PASS modules=" + modules + " scale=" + scale
        + " totalPx=" + total + " payload=" + r.getText());
  }
}
