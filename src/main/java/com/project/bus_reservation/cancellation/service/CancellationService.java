package com.project.bus_reservation.cancellation.service;

import com.project.bus_reservation.booking.entity.Booking;
import com.project.bus_reservation.booking.repository.BookingRepository;
import com.project.bus_reservation.bookingdetail.entity.BookingDetail;
import com.project.bus_reservation.bookingdetail.repository.BookingDetailRepository;
import com.project.bus_reservation.bus.entity.Bus;
import com.project.bus_reservation.bus.repository.BusRepository;
import com.project.bus_reservation.cancellation.dto.request.CancellationRequest;
import com.project.bus_reservation.exception.custom.NotFoundException;
import com.project.bus_reservation.exception.enums.ErrorCode;
import com.project.bus_reservation.seats.entity.Seat;
import com.project.bus_reservation.seats.repository.SeatRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class CancellationService {
    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private BookingDetailRepository bookingDetailRepository;

    @Autowired
    private SeatRepository seatRepository;

    @Autowired
    private BusRepository busRepository;

    public void cancelBookingByBookingId(String userId, String bookingId, CancellationRequest cancellationRequest) {
        Booking booking = bookingRepository.findById(bookingId).block();
        boolean matches = booking != null && (
                (booking.getUserId() != null && userId.equals(booking.getUserId()))
                        || (booking.getUser() != null && userId.equals(booking.getUser().getId()))
        );
        if (!matches) {
            throw new NotFoundException(ErrorCode.BOOKING_NOT_FOUND, "Booking not found with id: " + bookingId);
        }

        Bus bus = resolveBus(booking);
        String busId = bus != null ? bus.getId() : null;

        if (cancellationRequest != null && cancellationRequest.getSeatNumbers() != null && booking.getBookingDetails() != null) {
            List<BookingDetail> detailsToCancel = new ArrayList<>();
            for (Integer seatNo : cancellationRequest.getSeatNumbers()) {
                BookingDetail matchedDetail = null;
                for (BookingDetail detail : booking.getBookingDetails()) {
                    if (detail.getSeat() != null
                            && seatNo != null
                            && seatNo.equals(detail.getSeat().getSeatNumber())
                            && !detailsToCancel.contains(detail)) {
                        matchedDetail = detail;
                        break;
                    }
                }
                if (matchedDetail == null) {
                    throw new NotFoundException(ErrorCode.SEAT_NOT_FOUND,
                            "Seat number " + seatNo + " not found in booking with id: " + bookingId);
                }
                detailsToCancel.add(matchedDetail);
            }

            releaseSeats(bus, busId, detailsToCancel);
            booking.getBookingDetails().removeAll(detailsToCancel);

            for (BookingDetail detail : detailsToCancel) {
                if (detail.getId() != null) {
                    bookingDetailRepository.deleteById(detail.getId()).block();
                }
            }

            // If all details removed, delete the booking; otherwise update it
            if (booking.getBookingDetails().isEmpty()) {
                bookingRepository.deleteById(bookingId).block();
            } else {
                if (bus != null && booking.getBusTrip() != null) {
                    booking.getBusTrip().setBus(bus);
                }
                bookingRepository.save(booking).block();
            }
        } else {
            // Cancel entire booking — mark all seats as available
            if (booking.getBookingDetails() != null && !booking.getBookingDetails().isEmpty()) {
                releaseSeats(bus, busId, booking.getBookingDetails());
                for (BookingDetail detail : booking.getBookingDetails()) {
                    if (detail.getId() != null) {
                        bookingDetailRepository.deleteById(detail.getId()).block();
                    }
                }
            }
            bookingRepository.deleteById(bookingId).block();
        }
    }

    private void releaseSeats(Bus bus, String busId, List<BookingDetail> detailsToCancel) {
        List<Seat> busSeats = busId != null ? seatRepository.findByBusId(busId).collectList().block() : null;
        boolean busModified = false;

        for (BookingDetail detail : detailsToCancel) {
            Seat detailSeat = detail.getSeat();
            if (detailSeat == null) {
                continue;
            }
            String effectiveBusId = busId != null ? busId : detailSeat.getBusId();
            String seatId = detailSeat.getSeatId() != null ? detailSeat.getSeatId() : detailSeat.getId();
            Integer seatNumber = detailSeat.getSeatNumber();

            List<Seat> seatsForThisBus = (effectiveBusId != null && effectiveBusId.equals(busId))
                    ? busSeats
                    : (effectiveBusId != null ? seatRepository.findByBusId(effectiveBusId).collectList().block() : null);

            Seat collectionSeat = findMatchingSeat(seatsForThisBus, effectiveBusId, seatId, seatNumber);
            if (collectionSeat == null && seatId != null) {
                Seat directSeat = seatRepository.findById(seatId).block();
                if (directSeat != null && (effectiveBusId == null || directSeat.getBusId() == null || effectiveBusId.equals(directSeat.getBusId()))) {
                    collectionSeat = directSeat;
                }
            }
            if (collectionSeat == null) {
                collectionSeat = detailSeat;
            }

            collectionSeat.markAsAvailable();
            if (collectionSeat.getSeatId() != null) {
                collectionSeat.setId(collectionSeat.getSeatId());
            }
            seatRepository.save(collectionSeat).block();

            if (bus != null && bus.getSeats() != null) {
                Seat embeddedSeat = findMatchingSeat(bus.getSeats(), bus.getId(), seatId, seatNumber);
                if (embeddedSeat != null) {
                    embeddedSeat.markAsAvailable();
                    busModified = true;
                }
            }
        }

        if (busModified) {
            busRepository.save(bus).block();
        }
    }

    private Seat findMatchingSeat(List<Seat> seats, String busId, String seatId, Integer seatNumber) {
        if (seats == null) {
            return null;
        }
        if (seatId != null) {
            for (Seat seat : seats) {
                String currentSeatId = seat.getSeatId() != null ? seat.getSeatId() : seat.getId();
                if (seatId.equals(currentSeatId) || seatId.equals(seat.getId())) {
                    if (busId == null || seat.getBusId() == null || busId.equals(seat.getBusId())) {
                        return seat;
                    }
                }
            }
        }
        if (seatNumber != null) {
            for (Seat seat : seats) {
                if (seatNumber.equals(seat.getSeatNumber())
                        && (busId == null || seat.getBusId() == null || busId.equals(seat.getBusId()))) {
                    return seat;
                }
            }
        }
        return null;
    }

    private Bus resolveBus(Booking booking) {
        String busId = null;
        if (booking.getBusTrip() != null && booking.getBusTrip().getBus() != null) {
            busId = booking.getBusTrip().getBus().getId();
        }
        if (busId == null && booking.getBookingDetails() != null) {
            for (BookingDetail detail : booking.getBookingDetails()) {
                if (detail.getSeat() != null && detail.getSeat().getBusId() != null) {
                    busId = detail.getSeat().getBusId();
                    break;
                }
            }
        }
        if (busId != null) {
            Bus latestBus = busRepository.findById(busId).block();
            if (latestBus != null) {
                return latestBus;
            }
        }
        return booking.getBusTrip() != null ? booking.getBusTrip().getBus() : null;
    }
}
