package com.ggpay.bbps;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import com.ggpay.bbps.BbpsPayment.Status;

public interface BbpsPaymentRepository extends JpaRepository<BbpsPayment, Long> {

    /** Number and value of payments. */
    interface Total {
        long getPayments();
        BigDecimal getAmount();
    }

    interface DayTotal extends Total {
        LocalDate getDay();
    }

    @EntityGraph(attributePaths = "member")
    Optional<BbpsPayment> findWithMemberById(Long id);

    Optional<BbpsPayment> findByReferenceAndMemberId(String reference, Long memberId);

    // Website requests (no member)

    Page<BbpsPayment> findByMemberIsNullAndStatusNotOrderByCreatedAtDesc(Status status, Pageable pageable);

    Page<BbpsPayment> findByMemberIsNullAndStatusOrderByCreatedAtDesc(Status status, Pageable pageable);

    long countByMemberIsNullAndStatus(Status status);

    // Payments made by the retailers below a member ("path" is the member's path)

    String SEARCH = """
            from BbpsPayment p where p.memberPath like concat(:path, '%')
              and p.status <> com.ggpay.bbps.BbpsPayment.Status.DRAFT and (:status is null or p.status = :status)
              and p.createdAt >= :from and p.createdAt < :to
              and (:q = '' or p.reference = upper(:q) or p.clientRefId = upper(:q) or p.tid = :q or p.account = :q
                   or lower(p.billerName) like lower(concat('%', :q, '%'))
                   or (:customers = true and (p.mobile = :q or lower(p.customerName) like lower(concat('%', :q, '%')))))
            """;

    /** "customers": also look in the customer's name and mobile. Only for those who may see them. */
    @EntityGraph(attributePaths = "member")
    @Query("select p " + SEARCH + " order by p.createdAt desc")
    Page<BbpsPayment> search(String path, Status status, String q, boolean customers, LocalDateTime from, LocalDateTime to, Pageable pageable);

    /** The successful payments of the same search. */
    @Query("select count(p) as payments, coalesce(sum(p.amount), 0) as amount " + SEARCH
            + " and p.status = com.ggpay.bbps.BbpsPayment.Status.SUCCESS")
    Total searchPaid(String path, Status status, String q, boolean customers, LocalDateTime from, LocalDateTime to);

    @EntityGraph(attributePaths = {"member", "member.district", "member.parent", "member.parent.parent"})
    @Query("select p from BbpsPayment p where p.reference = :reference and p.memberPath like concat(:path, '%') and p.status <> com.ggpay.bbps.BbpsPayment.Status.DRAFT")
    Optional<BbpsPayment> findInNetwork(String path, String reference);

    @Query("""
            select count(p) as payments, coalesce(sum(p.amount), 0) as amount from BbpsPayment p
            where p.memberPath like concat(:path, '%') and p.status = com.ggpay.bbps.BbpsPayment.Status.SUCCESS
              and p.createdAt >= :from""")
    Total paidSince(String path, LocalDateTime from);

    @Query("""
            select cast(p.createdAt as LocalDate) as day, count(p) as payments, sum(p.amount) as amount from BbpsPayment p
            where p.memberPath like concat(:path, '%') and p.status = com.ggpay.bbps.BbpsPayment.Status.SUCCESS
              and p.createdAt >= :from group by cast(p.createdAt as LocalDate)""")
    List<DayTotal> paidPerDay(String path, LocalDateTime from);

    interface RetailerTotal extends Total {
        String getPath();
    }

    interface BillerTotal extends Total {
        String getBiller();
    }

    @Query("""
            select p.memberPath as path, count(p) as payments, sum(p.amount) as amount from BbpsPayment p
            where p.memberPath like concat(:path, '%') and p.status = com.ggpay.bbps.BbpsPayment.Status.SUCCESS
              and p.createdAt >= :from group by p.memberPath""")
    List<RetailerTotal> paidPerRetailer(String path, LocalDateTime from);

    @Query("""
            select p.billerName as biller, count(p) as payments, sum(p.amount) as amount from BbpsPayment p
            where p.memberPath like concat(:path, '%') and p.status = com.ggpay.bbps.BbpsPayment.Status.SUCCESS
              and p.createdAt >= :from group by p.billerName order by sum(p.amount) desc""")
    List<BillerTotal> paidPerBiller(String path, LocalDateTime from, Pageable pageable);

    long countByMemberPathStartingWithAndStatus(String path, Status status);

    boolean existsByReferenceAndMemberIsNullAndStatusNot(String reference, Status status);

    /**
     * Reserves a bill for one payment attempt. The database lets only one caller win,
     * so two clicks (or two people) cannot pay the same bill twice.
     * Returns 0 when it is already being paid, or the amount is no longer the confirmed one.
     */
    @Transactional
    @Modifying
    @Query("""
            update BbpsPayment p set p.status = com.ggpay.bbps.BbpsPayment.Status.PROCESSING,
                   p.clientRefId = :clientRefId, p.tid = null, p.updatedAt = :now
            where p.id = :id and p.amount = :amount
              and p.status in :from""")
    int startPayment(Long id, BigDecimal amount, String clientRefId, Collection<Status> from, LocalDateTime now);

    @Transactional
    @Modifying
    @Query("update BbpsPayment p set p.status = :to, p.updatedAt = :now where p.id = :id and p.status in :from")
    int changeStatus(Long id, Collection<Status> from, Status to, LocalDateTime now);

    @Transactional
    @Modifying
    @Query("""
            update BbpsPayment p set p.status = com.ggpay.bbps.BbpsPayment.Status.REQUESTED, p.updatedAt = :now
            where p.reference = :reference and p.member is null and p.status = com.ggpay.bbps.BbpsPayment.Status.DRAFT""")
    int confirm(String reference, LocalDateTime now);

    @Transactional
    long deleteByStatusAndCreatedAtBefore(Status status, LocalDateTime before);
}
