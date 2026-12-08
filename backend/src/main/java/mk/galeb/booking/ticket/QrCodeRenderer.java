package mk.galeb.booking.ticket;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import javax.imageio.ImageIO;
import org.springframework.stereotype.Component;

/** QR code images of ticket tokens: black on white PNG, error correction level M. */
@Component
public class QrCodeRenderer {

	/** Big enough to scan from a phone screen or a print, small enough for an email */
	public static final int DEFAULT_SIZE = 360;

	private static final Map<EncodeHintType, Object> HINTS = Map.of(EncodeHintType.ERROR_CORRECTION,
			ErrorCorrectionLevel.M, EncodeHintType.MARGIN, 2, EncodeHintType.CHARACTER_SET, "US-ASCII");

	public byte[] png(String token) {
		return png(token, DEFAULT_SIZE);
	}

	public byte[] png(String token, int sizePx) {
		BitMatrix matrix;
		try {
			matrix = new QRCodeWriter().encode(token, BarcodeFormat.QR_CODE, sizePx, sizePx, HINTS);
		}
		catch (WriterException e) {
			throw new IllegalArgumentException("Can't make a QR code of the token", e);
		}
		BufferedImage image = new BufferedImage(matrix.getWidth(), matrix.getHeight(), BufferedImage.TYPE_BYTE_BINARY);
		for (int y = 0; y < matrix.getHeight(); y++) {
			for (int x = 0; x < matrix.getWidth(); x++) {
				image.setRGB(x, y, matrix.get(x, y) ? 0x000000 : 0xFFFFFF);
			}
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try {
			ImageIO.write(image, "png", out);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return out.toByteArray();
	}

}
