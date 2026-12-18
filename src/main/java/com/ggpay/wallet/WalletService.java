package com.ggpay.wallet;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ggpay.ProblemException;
import com.ggpay.member.Member;
import com.ggpay.member.MemberRepository;
import com.ggpay.member.Role;
import com.ggpay.wallet.WalletEntry.Type;

/**
 * The only place that changes a balance. Every change holds the member's row until it is finished
 * and adds one statement line, so the balance always equals the sum of the lines.
 */
@Service
public class WalletService {

    private static final BigDecimal MAX_TRANSFER = new BigDecimal("1000000");
    private static final Pattern REFERENCE = Pattern.compile("[A-Z0-9]{10,20}");

    private final MemberRepository members;
    private final WalletEntryRepository entries;

    public WalletService(MemberRepository members, WalletEntryRepository entries) {
        this.members = members;
        this.entries = entries;
    }

    /**
     * Moves balance between me and a member I created: to the member, or back to me.
     * The reference comes from the form, so sending the same form twice moves the money once.
     */
    @Transactional
    public void transfer(Long myId, Long memberId, BigDecimal amount, boolean takeBack, String note, String reference) {
        if (amount == null || amount.compareTo(BigDecimal.ONE) < 0 || amount.compareTo(MAX_TRANSFER) > 0
                || amount.stripTrailingZeros().scale() > 2) {
            throw new ProblemException("Please enter an amount from 1 to 10,00,000.");
        }
        if (reference == null || !REFERENCE.matcher(reference).matches()) {
            throw new ProblemException("Please open the page again and repeat the transfer.");
        }
        List<Member> both = members.lock(List.of(myId, memberId));
        Member me = both.stream().filter(m -> m.getId().equals(myId)).findFirst().orElseThrow();
        Member member = both.stream().filter(m -> m.getId().equals(memberId) && me.isParentOf(m)).findFirst()
                .orElseThrow(() -> new ProblemException("You can move balance only to members you created."));
        if (!takeBack && !member.isActive()) {
            throw new ProblemException("This member is blocked. Unblock them before sending balance.");
        }
        Type mine = takeBack ? Type.RETURNED : Type.SENT;
        if (entries.findByMemberIdAndTypeAndReference(myId, mine, reference).isPresent()) {
            throw new ProblemException("This transfer is already done.");
        }
        String extra = note == null || note.isBlank() ? "" : " - " + note.trim();
        BigDecimal toMember = takeBack ? amount.negate() : amount;
        add(me, mine, toMember.negate(), reference, (takeBack ? "From " : "To ") + name(member) + extra);
        add(member, takeBack ? Type.TAKEN_BACK : Type.RECEIVED, toMember, reference,
                (takeBack ? "By " : "From ") + name(me) + extra);
    }

    /** Takes the money for a bill before it is paid. Fails when the balance is too low. */
    @Transactional
    public void charge(Long memberId, BigDecimal amount, String reference, String note) {
        add(members.lock(List.of(memberId)).get(0), Type.BILL_PAYMENT, amount.negate(), reference, note);
    }

    /** Gives back exactly what was charged under this reference, once. Does nothing when there was no charge. */
    @Transactional
    public void refund(Long memberId, String reference) {
        Member member = members.lock(List.of(memberId)).get(0);
        entries.findByMemberIdAndTypeAndReference(memberId, Type.BILL_PAYMENT, reference)
                .filter(charge -> entries.findByMemberIdAndTypeAndReference(memberId, Type.REFUND, reference).isEmpty())
                .ifPresent(charge -> add(member, Type.REFUND, charge.getAmount().negate(), reference, charge.getNote()));
    }

    public Page<WalletEntry> statement(Long memberId, int page, int size) {
        return entries.findByMemberIdOrderByIdDesc(memberId, PageRequest.of(Math.max(page, 0), size));
    }

    private void add(Member member, Type type, BigDecimal amount, String reference, String note) {
        BigDecimal after = member.getBalance().add(amount);
        if (amount.signum() < 0 && after.signum() < 0 && member.getRole() != Role.ADMIN) {
            throw new ProblemException(type == Type.TAKEN_BACK
                    ? "The member does not have this much balance." : "Your wallet balance is too low.");
        }
        members.setBalance(member.getId(), after);
        entries.save(new WalletEntry(member, type, amount, after, reference, note));
    }

    private static String name(Member member) {
        return member.getShopName() + " (" + member.getCode() + ")";
    }
}
