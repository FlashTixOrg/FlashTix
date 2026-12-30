package ma.flashtix.notification.service;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** Génère le PDF des billets d'une commande : une page A4 par billet, avec son QR code. */
@Component
public class TicketPdfGenerator {

    /** Un billet : les champs vides ne sont pas affichés. */
    public record Ticket(String ticketId, String category, String seat, String price, byte[] qrPng) {
    }

    private static final Color NAVY = new Color(0x10, 0x1b, 0x35);
    private static final Color GOLD = new Color(0xf4, 0xcd, 0x70);
    private static final Color CREAM = new Color(0xfc, 0xf8, 0xef);
    private static final Color LABEL = new Color(0x65, 0x45, 0x55);
    private static final Color TEXT = new Color(0x2d, 0x19, 0x26);
    private static final float QR_SIZE = 190;

    /** Polices embarquées dans le PDF : elles couvrent les accents et l'arabe. */
    private final BaseFont regular = font("DejaVuSans.ttf");
    private final BaseFont bold = font("DejaVuSans-Bold.ttf");

    public byte[] generate(long bookingId, String eventTitle, String eventDate, String venue, List<Ticket> tickets) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Document document = new Document(PageSize.A4, 48, 48, 48, 48)) {
            PdfWriter.getInstance(document, out);
            document.addTitle("FlashTix - Commande n° " + bookingId);
            document.open();
            for (int i = 0; i < tickets.size(); i++) {
                document.newPage();
                document.add(page(bookingId, eventTitle, eventDate, venue, tickets.get(i), i + 1, tickets.size()));
            }
        } catch (DocumentException e) {
            throw new IllegalStateException("Génération du PDF impossible", e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    private PdfPTable page(long bookingId, String eventTitle, String eventDate, String venue,
                           Ticket ticket, int number, int count) throws IOException {
        PdfPTable table = new PdfPTable(1);
        table.setWidthPercentage(100);

        PdfPCell header = new PdfPCell();
        header.setRunDirection(PdfWriter.RUN_DIRECTION_LTR); // active aussi la mise en forme des titres en arabe
        header.setBackgroundColor(NAVY);
        header.setBorder(Rectangle.BOTTOM);
        header.setBorderColor(GOLD);
        header.setBorderWidth(3);
        header.setPaddingLeft(28);
        header.setPaddingRight(28);
        header.setPaddingTop(12);
        header.setPaddingBottom(20);
        header.addElement(new Paragraph(20, "FlashTix", new Font(bold, 14, Font.NORMAL, GOLD)));
        header.addElement(new Paragraph(32, eventTitle, new Font(bold, 20, Font.NORMAL, Color.WHITE)));
        header.addElement(new Paragraph(22, "Réservation confirmée · Billet " + number + " sur " + count,
                new Font(regular, 11, Font.NORMAL, Color.WHITE)));
        table.addCell(header);

        field(table, "Date et heure", eventDate);
        field(table, "Lieu", venue);
        field(table, "Catégorie", ticket.category());
        field(table, "Place", ticket.seat());
        field(table, "Prix", ticket.price());
        field(table, "Commande", "n° " + bookingId);
        field(table, "Billet", ticket.ticketId());

        Image qr = Image.getInstance(ticket.qrPng());
        qr.scaleAbsolute(QR_SIZE, QR_SIZE);
        PdfPCell qrCell = new PdfPCell(qr, false);
        qrCell.setHorizontalAlignment(Element.ALIGN_CENTER);
        qrCell.setBorder(Rectangle.NO_BORDER);
        qrCell.setBackgroundColor(CREAM);
        qrCell.setPaddingTop(22);
        table.addCell(qrCell);

        PdfPCell help = cell("Présentez ce QR code à l'entrée.", new Font(regular, 10, Font.NORMAL, LABEL), 10, 22);
        help.setHorizontalAlignment(Element.ALIGN_CENTER);
        table.addCell(help);
        return table;
    }

    private void field(PdfPTable table, String label, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        table.addCell(cell(label, new Font(bold, 9, Font.NORMAL, LABEL), 12, 2));
        table.addCell(cell(value, new Font(regular, 13, Font.NORMAL, TEXT), 0, 2));
    }

    private static PdfPCell cell(String text, Font font, float top, float bottom) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setRunDirection(PdfWriter.RUN_DIRECTION_LTR);
        cell.setBackgroundColor(CREAM);
        cell.setBorder(Rectangle.NO_BORDER);
        cell.setPaddingLeft(28);
        cell.setPaddingRight(28);
        cell.setPaddingTop(top);
        cell.setPaddingBottom(bottom);
        cell.setUseAscender(true);
        cell.setUseDescender(true);
        return cell;
    }

    private static BaseFont font(String file) {
        try {
            byte[] bytes = new ClassPathResource("fonts/" + file).getContentAsByteArray();
            return BaseFont.createFont(file, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true, bytes, null);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
