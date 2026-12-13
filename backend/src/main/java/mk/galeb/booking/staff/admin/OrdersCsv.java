package mk.galeb.booking.staff.admin;

import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Orders as a CSV file for comparing with the bank's statement, made for Excel in North
 * Macedonia: semicolons (the list separator where the decimal mark is a comma), UTF-8 with a byte
 * order mark (so Cyrillic opens correctly), and no cell that Excel would run as a formula.
 */
final class OrdersCsv {

	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

	private static final String HEADER = String.join(";", "Креирана", "Платена", "Нарачка", "Нарачка во банка",
			"Референца од банка", "Статус", "Поаѓање", "Датум", "До", "Места", "Износ (МКД)", "Е-пошта", "Телефон");

	private OrdersCsv() {
	}

	static byte[] of(List<AdminRepository.OrderLine> orders) {
		StringBuilder csv = new StringBuilder("﻿").append(HEADER).append("\r\n");
		for (AdminRepository.OrderLine order : orders) {
			csv.append(String.join(";", cell(order.createdLocal() == null ? "" : TIME.format(order.createdLocal())),
					cell(order.paidLocal() == null ? "" : TIME.format(order.paidLocal())), cell(order.publicId()),
					cell(order.gatewayOrderId()), cell(order.gatewayRef()), cell(order.status().name()),
					cell(order.runId()), cell(order.travelDate().toString()), cell(order.toCity()),
					Integer.toString(order.seats()), Integer.toString(order.amountMkd()), cell(order.email()),
					cell(order.phone())))
				.append("\r\n");
		}
		return csv.toString().getBytes(StandardCharsets.UTF_8);
	}

	/** Quoted; text Excel would read as a formula (= + - @, tab, return) starts with an apostrophe */
	static String cell(String value) {
		if (value == null) {
			return "";
		}
		String safe = !value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0 ? "'" + value : value;
		return "\"" + safe.replace("\"", "\"\"") + "\"";
	}

}
