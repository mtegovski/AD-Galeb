package mk.galeb.booking.ticket;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

import mk.galeb.booking.common.SiteLocale;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.Image;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * The tickets as a PDF, one A6 page per ticket, with the same content as the email and a large QR
 * code. Open Sans is embedded (Identity-H), since the standard PDF fonts have no Cyrillic.
 */
@Component
public class TicketPdfRenderer {

	private static final float QR_SIZE = 150;

	/** Rendered larger than shown, so a printed code stays sharp */
	private static final int QR_PIXELS = 600;

	private static final Color GRAY = new Color(0x61, 0x61, 0x61);

	private static final Color DARK_BLUE = new Color(0x0d, 0x47, 0xa1);

	private static final Color RED = new Color(0xb7, 0x1c, 0x1c);

	private final BaseFont regular;

	private final BaseFont bold;

	private final QrCodeRenderer qr;

	private final TicketTexts texts;

	TicketPdfRenderer(QrCodeRenderer qr, TicketTexts texts) {
		this.qr = qr;
		this.texts = texts;
		this.regular = font("OpenSans-Regular.ttf");
		this.bold = font("OpenSans-Bold.ttf");
	}

	private static BaseFont font(String file) {
		try (InputStream in = new ClassPathResource("fonts/" + file).getInputStream()) {
			return BaseFont.createFont(file, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, false, in.readAllBytes(), null);
		}
		catch (IOException e) {
			throw new UncheckedIOException("Can't load the PDF font " + file, e);
		}
	}

	public byte[] render(OrderTickets tickets) {
		SiteLocale locale = tickets.order().locale();
		OrderTickets.Trip trip = tickets.trip();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		Document document = new Document(PageSize.A6, 20, 20, 16, 16);
		PdfWriter.getInstance(document, out);
		document.addTitle(texts.subject(tickets));
		document.addAuthor(texts.message(locale, "company.name"));
		document.open();
		try {
			boolean first = true;
			for (TicketRepository.TicketRow ticket : tickets.tickets()) {
				if (!first) {
					document.newPage();
				}
				first = false;
				page(document, tickets, trip, ticket, locale);
			}
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		finally {
			document.close();
		}
		return out.toByteArray();
	}

	private void page(Document document, OrderTickets tickets, OrderTickets.Trip trip,
			TicketRepository.TicketRow ticket, SiteLocale locale) throws IOException {
		Paragraph company = new Paragraph(texts.message(locale, "company.name") + " · galeb.mk",
				new Font(regular, 7, Font.NORMAL, GRAY));
		document.add(company);

		// Open Sans has no arrow (→); an en dash it has
		Paragraph route = new Paragraph(trip.fromCity() + " – " + trip.toCity(), new Font(bold, 14, Font.NORMAL, DARK_BLUE));
		route.setSpacingBefore(2);
		document.add(route);

		StringBuilder when = new StringBuilder(trip.date().format(TicketTexts.DATE)).append("  ·  ")
			.append(texts.message(locale, "mail.departure", trip.fromCity()))
			.append(' ')
			.append(trip.departureTime().format(TicketTexts.TIME));
		document.add(new Paragraph(when.toString(), new Font(bold, 8.5f)));
		if (trip.arrivalTime() != null) {
			String arrival = texts.message(locale, "mail.arrival") + ' ' + trip.arrivalTime().format(TicketTexts.TIME)
					+ (trip.arrivalDayOffset() > 0 ? ' ' + texts.message(locale, "mail.nextDay") : "");
			document.add(new Paragraph(arrival, new Font(regular, 8)));
		}
		if (trip.boardingLabel() != null) {
			document.add(new Paragraph(texts.message(locale, "mail.boarding") + ": " + trip.boardingLabel(),
					new Font(regular, 8)));
		}

		Image code = Image.getInstance(qr.png(ticket.token(), QR_PIXELS));
		code.scaleAbsolute(QR_SIZE, QR_SIZE);
		code.setAlignment(Element.ALIGN_CENTER);
		code.setSpacingBefore(4);
		document.add(code);

		Paragraph number = new Paragraph(ticket.ticketNo(), new Font(bold, 13));
		number.setAlignment(Element.ALIGN_CENTER);
		document.add(number);

		PdfPTable details = new PdfPTable(new float[] { 2, 3 });
		details.setWidthPercentage(100);
		details.setSpacingBefore(4);
		row(details, texts.message(locale, "ticket.passenger"), new Phrase(ticket.name(), new Font(bold, 9)));
		Phrase type = new Phrase(texts.type(locale, ticket.type()), new Font(regular, 8.5f));
		if (TicketTexts.needsId(ticket.type())) {
			type.add(new Phrase(" · " + texts.message(locale, "ticket.checkId"), new Font(bold, 8.5f, Font.NORMAL, RED)));
		}
		row(details, texts.message(locale, "ticket.type"), type);
		row(details, texts.message(locale, "ticket.fare"),
				new Phrase(texts.fare(locale, ticket), new Font(regular, 8.5f)));
		row(details, texts.message(locale, "ticket.price"),
				new Phrase(texts.money(locale, ticket.priceMkd()), new Font(regular, 8.5f)));
		row(details, texts.message(locale, "mail.reference"),
				new Phrase(tickets.order().gatewayOrderId(), new Font(regular, 8.5f)));
		document.add(details);

		Paragraph note = new Paragraph(texts.message(locale, "ticket.showDriver"), new Font(regular, 7, Font.NORMAL, GRAY));
		note.setSpacingBefore(4);
		note.setAlignment(Element.ALIGN_CENTER);
		document.add(note);
	}

	private void row(PdfPTable table, String label, Phrase value) {
		PdfPCell name = new PdfPCell(new Phrase(label, new Font(regular, 8, Font.NORMAL, GRAY)));
		PdfPCell content = new PdfPCell(value);
		for (PdfPCell cell : new PdfPCell[] { name, content }) {
			cell.setBorder(Rectangle.NO_BORDER);
			cell.setPaddingTop(1);
			cell.setPaddingBottom(1.5f);
			cell.setPaddingLeft(0);
			table.addCell(cell);
		}
	}

}
