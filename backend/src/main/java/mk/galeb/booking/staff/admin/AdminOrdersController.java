package mk.galeb.booking.staff.admin;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.SiteLocale;
import mk.galeb.booking.order.OrderAdmin;
import mk.galeb.booking.order.OrderRepository;
import mk.galeb.booking.order.OrderStatus;
import mk.galeb.booking.quota.QuotaService;
import mk.galeb.booking.staff.StaffMessages;
import mk.galeb.booking.staff.StaffTime;
import mk.galeb.booking.staff.StaffUser;
import mk.galeb.booking.ticket.TicketAdmin;
import mk.galeb.booking.timetable.Run;
import mk.galeb.booking.timetable.Timetable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.UriUtils;

/**
 * The office's order pages: search (and export for the bank statement), one order with its
 * passengers, tickets, emails and bank messages, and what can be done with it.
 */
@Controller
class AdminOrdersController {

	private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

	private final AdminRepository repository;

	private final OrderAdmin orderAdmin;

	private final TicketAdmin ticketAdmin;

	private final Timetable timetable;

	private final QuotaService quota;

	private final OrderRepository orders;

	AdminOrdersController(AdminRepository repository, OrderAdmin orderAdmin, TicketAdmin ticketAdmin,
			Timetable timetable, QuotaService quota, OrderRepository orders) {
		this.orders = orders;
		this.repository = repository;
		this.orderAdmin = orderAdmin;
		this.ticketAdmin = ticketAdmin;
		this.timetable = timetable;
		this.quota = quota;
	}

	@GetMapping("/staff/orders")
	String search(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
			@RequestParam(required = false) OrderStatus status, @RequestParam(required = false) String run,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate paidFrom,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate paidTo,
			@RequestParam(required = false) String q, Model model) {
		List<AdminRepository.OrderLine> orders = repository.search(search(date, status, run, paidFrom, paidTo, q));
		model.addAttribute("orders", orders);
		model.addAttribute("limitReached", orders.size() >= AdminRepository.LIMIT);
		model.addAttribute("limit", AdminRepository.LIMIT);
		model.addAttribute("statuses", OrderStatus.values());
		model.addAttribute("runs", timetable.runs().stream().map(Run::id).toList());
		model.addAttribute("needsReview", repository.countWithStatus(OrderStatus.NEEDS_REVIEW));
		model.addAttribute("refundsDue", repository.countWithStatus(OrderStatus.REFUND_DUE));
		model.addAttribute("date", date);
		model.addAttribute("status", status);
		model.addAttribute("run", run);
		model.addAttribute("paidFrom", paidFrom);
		model.addAttribute("paidTo", paidTo);
		model.addAttribute("q", q);
		return "staff/orders";
	}

	@GetMapping(path = "/staff/orders", params = "format=csv")
	ResponseEntity<byte[]> csv(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
			@RequestParam(required = false) OrderStatus status, @RequestParam(required = false) String run,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate paidFrom,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate paidTo,
			@RequestParam(required = false) String q) {
		byte[] body = OrdersCsv.of(repository.search(search(date, status, run, paidFrom, paidTo, q)));
		return ResponseEntity.ok()
			.contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
			.header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("galeb-orders.csv").build().toString())
			.body(body);
	}

	@GetMapping("/staff/orders/{publicId}")
	String order(@PathVariable String publicId, Model model) {
		AdminRepository.OrderLine order = repository.order(publicId)
			.orElseThrow(() -> new BookingException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "No such order"));
		model.addAttribute("order", order);
		model.addAttribute("toName", timetable.cityName(order.toCity(), SiteLocale.MK));
		model.addAttribute("passengers", repository.passengers(order.id()));
		model.addAttribute("emails", repository.emails(order.id()));
		model.addAttribute("paymentEvents", repository.paymentEvents(order.id()));
		boolean paid = order.paidAt() != null;
		boolean unsettled = order.status() == OrderStatus.ISSUED || order.status() == OrderStatus.PAID
				|| (order.status() == OrderStatus.NEEDS_REVIEW && paid);
		// Cancelled by the passenger: only the refund itself is left
		boolean refundDue = order.status() == OrderStatus.REFUND_DUE;
		model.addAttribute("refundDue", refundDue ? orders.refundDue(order.id()).orElse(0) : null);
		boolean cancelled = quota.cancelled(order.runId(), order.travelDate());
		model.addAttribute("departureCancelled", cancelled);
		model.addAttribute("canResend", order.status() == OrderStatus.ISSUED && !cancelled);
		model.addAttribute("canRefund", unsettled || refundDue);
		model.addAttribute("canRebook", unsettled && cancelled);
		model.addAttribute("maxNote", OrderAdmin.MAX_NOTE);
		model.addAttribute("canIssue", order.status() == OrderStatus.NEEDS_REVIEW && paid && !cancelled);
		model.addAttribute("canCancel", order.status() == OrderStatus.NEEDS_REVIEW && !paid);
		return "staff/order";
	}

	@PostMapping("/staff/orders/{publicId}/resend")
	String resend(@PathVariable String publicId, @RequestParam(required = false) String email,
			@AuthenticationPrincipal StaffUser staff, RedirectAttributes redirect) {
		String corrected = StringUtils.hasText(email) ? email.strip() : null;
		if (corrected != null && (corrected.length() > 254 || !EMAIL.matcher(corrected).matches())) {
			redirect.addFlashAttribute("error", StaffMessages.of("INVALID_EMAIL", "Invalid email"));
			return back(publicId);
		}
		return act(publicId, redirect, corrected == null ? "Билетите се испратени повторно."
				: "Е-поштата е сменета и билетите се испратени на неа.", () -> {
					long id = repository.order(publicId)
						.orElseThrow(() -> new BookingException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "No such order"))
						.id();
					ticketAdmin.resend(id, corrected == null ? null : corrected.toLowerCase(Locale.ROOT), staff.getUsername());
				});
	}

	@PostMapping("/staff/orders/{publicId}/refund")
	String refund(@PathVariable String publicId, @RequestParam(defaultValue = "false") boolean confirmed,
			@AuthenticationPrincipal StaffUser staff, RedirectAttributes redirect) {
		if (!confirmed) {
			redirect.addFlashAttribute("error", "Потврдете дека парите се вратени преку банката.");
			return back(publicId);
		}
		return act(publicId, redirect, "Нарачката е означена како вратена; билетите се поништени.",
				() -> orderAdmin.refund(publicId, staff.getUsername()));
	}

	@PostMapping("/staff/orders/{publicId}/rebook")
	String rebook(@PathVariable String publicId, @RequestParam(required = false) String note,
			@AuthenticationPrincipal StaffUser staff, RedirectAttributes redirect) {
		return act(publicId, redirect, "Нарачката е означена како пребукирана на шалтер; онлајн билетите се поништени.",
				() -> orderAdmin.rebook(publicId, note, staff.getUsername()));
	}

	@PostMapping("/staff/orders/{publicId}/issue")
	String issue(@PathVariable String publicId, @AuthenticationPrincipal StaffUser staff, RedirectAttributes redirect) {
		return act(publicId, redirect, "Билетите се издадени и испратени.",
				() -> orderAdmin.issueReviewed(publicId, staff.getUsername()));
	}

	@PostMapping("/staff/orders/{publicId}/cancel")
	String cancel(@PathVariable String publicId, @RequestParam(defaultValue = "false") boolean confirmed,
			@AuthenticationPrincipal StaffUser staff, RedirectAttributes redirect) {
		if (!confirmed) {
			redirect.addFlashAttribute("error", "Потврдете дека банката не ја наплатила нарачката.");
			return back(publicId);
		}
		return act(publicId, redirect, "Нарачката е откажана.", () -> orderAdmin.cancelUnpaid(publicId, staff.getUsername()));
	}

	@PostMapping("/staff/tickets/{ticketNo}/void")
	String voidTicket(@PathVariable String ticketNo, @RequestParam String order,
			@AuthenticationPrincipal StaffUser staff, RedirectAttributes redirect) {
		return act(order, redirect, "Билетот " + ticketNo + " е поништен.",
				() -> ticketAdmin.voidTicket(ticketNo, staff.getUsername()));
	}

	/** Does the action and goes back to the order, with what happened */
	private String act(String publicId, RedirectAttributes redirect, String done, Runnable action) {
		try {
			action.run();
			redirect.addFlashAttribute("notice", done);
		}
		catch (BookingException e) {
			redirect.addFlashAttribute("error", StaffMessages.of(e.code(), e.getMessage()));
		}
		return back(publicId);
	}

	private static String back(String publicId) {
		return "redirect:/staff/orders/" + UriUtils.encodePathSegment(publicId, StandardCharsets.UTF_8);
	}

	private static AdminRepository.Search search(LocalDate date, OrderStatus status, String run, LocalDate paidFrom,
			LocalDate paidTo, String q) {
		return new AdminRepository.Search(date, status, StringUtils.hasText(run) ? run.strip() : null,
				paidFrom == null ? null : StaffTime.startOfDayUtc(paidFrom),
				paidTo == null ? null : StaffTime.startOfDayUtc(paidTo.plusDays(1)),
				StringUtils.hasText(q) ? q.strip() : null);
	}

}
