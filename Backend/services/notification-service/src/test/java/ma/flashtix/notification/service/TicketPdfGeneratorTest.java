package ma.flashtix.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.lowagie.text.pdf.PRStream;
import com.lowagie.text.pdf.PdfDictionary;
import com.lowagie.text.pdf.PdfName;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.awt.image.BufferedImage;
import java.util.List;
import ma.flashtix.notification.service.TicketPdfGenerator.Ticket;
import org.junit.jupiter.api.Test;

class TicketPdfGeneratorTest {

    private final TicketPdfGenerator generator = new TicketPdfGenerator();
    private final QrCodeGenerator qrCodes = new QrCodeGenerator();

    private Ticket ticket(String id, String seat) {
        return new Ticket(id, "Tribune", seat, "300 MAD", qrCodes.png("FTX1." + id));
    }

    @Test
    void onePagePerTicketWithItsOwnQrCode() throws Exception {
        PdfReader pdf = new PdfReader(generator.generate(42, "Théâtre à Fès", "samedi 20 juin 2026 à 20h00", "Fès",
                List.of(ticket("42-1", "A12"), ticket("42-2", "A13"))));

        assertThat(pdf.getNumberOfPages()).isEqualTo(2);
        PdfTextExtractor text = new PdfTextExtractor(pdf);
        assertThat(text.getTextFromPage(1)).contains("Théâtre à Fès", "Billet 1 sur 2", "A12", "300 MAD");
        assertThat(text.getTextFromPage(2)).contains("Billet 2 sur 2", "A13").doesNotContain("A12");
        assertThat(qrCodeOf(pdf, 1)).isEqualTo("FTX1.42-1");
        assertThat(qrCodeOf(pdf, 2)).isEqualTo("FTX1.42-2");
    }

    @Test
    void acceptsMissingFieldsLongAndArabicTitles() throws Exception {
        byte[] pdf = generator.generate(7, "مهرجان الموسيقى 🎵 " + "Festival des musiques sacrées ".repeat(6), "", null,
                List.of(new Ticket("7-1", null, null, null, qrCodes.png("x"))));

        assertThat(new PdfReader(pdf).getNumberOfPages()).isEqualTo(1);
    }

    /** Lit le QR code depuis l'image contenue dans la page. */
    private static String qrCodeOf(PdfReader pdf, int page) throws Exception {
        PdfDictionary images = pdf.getPageN(page).getAsDict(PdfName.RESOURCES).getAsDict(PdfName.XOBJECT);
        for (PdfName name : images.getKeys()) {
            PRStream stream = (PRStream) PdfReader.getPdfObject(images.get(name));
            if (!PdfName.IMAGE.equals(stream.getAsName(PdfName.SUBTYPE))) {
                continue;
            }
            int width = stream.getAsNumber(PdfName.WIDTH).intValue();
            int height = stream.getAsNumber(PdfName.HEIGHT).intValue();
            byte[] raw = PdfReader.getStreamBytes(stream);
            assertThat(raw).as("image RVB, 8 bits par couleur").hasSize(width * height * 3);
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR);
            for (int i = 0; i < width * height; i++) {
                image.setRGB(i % width, i / width, raw[3 * i] == 0 ? 0 : 0xffffff);
            }
            return new QRCodeReader().decode(new BinaryBitmap(
                    new HybridBinarizer(new BufferedImageLuminanceSource(image)))).getText();
        }
        throw new AssertionError("Pas d'image dans la page " + page);
    }
}
