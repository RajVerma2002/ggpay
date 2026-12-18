package com.ggpay.member;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ggpay.Codes;
import com.ggpay.ProblemException;

/** Creates members and manages their details and access. */
@Service
public class MemberService implements ApplicationRunner {

    /** State or union territory, and the letters its district codes start with. */
    public static final Map<String, String> STATES = new TreeMap<>(Map.ofEntries(
            Map.entry("Andaman and Nicobar Islands", "AN"), Map.entry("Andhra Pradesh", "AP"),
            Map.entry("Arunachal Pradesh", "AR"), Map.entry("Assam", "AS"), Map.entry("Bihar", "BR"),
            Map.entry("Chandigarh", "CH"), Map.entry("Chhattisgarh", "CG"),
            Map.entry("Dadra and Nagar Haveli and Daman and Diu", "DD"), Map.entry("Delhi", "DL"),
            Map.entry("Goa", "GA"), Map.entry("Gujarat", "GJ"), Map.entry("Haryana", "HR"),
            Map.entry("Himachal Pradesh", "HP"), Map.entry("Jammu and Kashmir", "JK"), Map.entry("Jharkhand", "JH"),
            Map.entry("Karnataka", "KA"), Map.entry("Kerala", "KL"), Map.entry("Ladakh", "LA"),
            Map.entry("Lakshadweep", "LD"), Map.entry("Madhya Pradesh", "MP"), Map.entry("Maharashtra", "MH"),
            Map.entry("Manipur", "MN"), Map.entry("Meghalaya", "ML"), Map.entry("Mizoram", "MZ"),
            Map.entry("Nagaland", "NL"), Map.entry("Odisha", "OD"), Map.entry("Puducherry", "PY"),
            Map.entry("Punjab", "PB"), Map.entry("Rajasthan", "RJ"), Map.entry("Sikkim", "SK"),
            Map.entry("Tamil Nadu", "TN"), Map.entry("Telangana", "TS"), Map.entry("Tripura", "TR"),
            Map.entry("Uttar Pradesh", "UP"), Map.entry("Uttarakhand", "UK"), Map.entry("West Bengal", "WB")));

    /** The member form. State and district are asked only for a master distributor; the others get them from above. */
    public record Form(String ownerName, String shopName, String mobile, String email, String state, String district,
                       String city, String pincode, String address) {

        public static Form of(Member m) {
            return new Form(m.getOwnerName(), m.getShopName(), m.getUsername(), m.getEmail(),
                    m.getDistrict() == null ? m.getState() : m.getDistrict().getState(),
                    m.getDistrict() == null ? "" : m.getDistrict().getName(), m.getCity(), m.getPincode(), m.getAddress());
        }
    }

    public record Created(Member member, String password) {}

    private static final Logger log = LoggerFactory.getLogger(MemberService.class);
    private static final Pattern NAME = Pattern.compile("[\\p{L}][\\p{L} .'()-]{1,59}");
    private static final Pattern MOBILE = Pattern.compile("[6-9][0-9]{9}");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    private static final Pattern PINCODE = Pattern.compile("[1-9][0-9]{5}");
    private static final Pattern EKO_CODE = Pattern.compile("[A-Za-z0-9]{0,20}");

    private final MemberRepository repository;
    private final DistrictRepository districts;
    private final PasswordEncoder encoder;
    private final String adminUsername;
    private final String adminPassword;
    private final String adminEmail;
    private final String brand;

    public MemberService(MemberRepository repository, DistrictRepository districts, PasswordEncoder encoder,
                         @Value("${ggpay.admin.username:admin}") String adminUsername,
                         @Value("${ggpay.admin.password:}") String adminPassword,
                         @Value("${ggpay.admin.email:}") String adminEmail,
                         @Value("${ggpay.site.brand:GGPAY}") String brand) {
        this.repository = repository;
        this.districts = districts;
        this.encoder = encoder;
        this.adminUsername = adminUsername;
        this.adminPassword = adminPassword;
        this.adminEmail = adminEmail.trim();
        this.brand = brand;
    }

    /** At every start the admin gets the login from the settings, or a temporary password when none is set. */
    @Override
    public void run(ApplicationArguments args) {
        Member admin = repository.findFirstByRole(Role.ADMIN).orElseGet(() -> {
            Member m = new Member();
            m.setRole(Role.ADMIN);
            m.setCode("ADMIN");
            m.setPath("ADMIN/");
            m.setOwnerName("Administrator");
            m.setShopName(brand);
            return m;
        });
        String password = adminPassword;
        if (password.isBlank()) {
            password = Codes.random(12);
            log.warn("No admin password set (ggpay.admin.password / GGPAY_ADMIN_PASSWORD). "
                    + "Temporary admin login for this run -> username: {}  password: {}", adminUsername, password);
        }
        admin.setUsername(adminUsername);
        admin.setEmail(adminEmail.isEmpty() ? null : adminEmail);
        admin.setPasswordHash(encoder.encode(password));
        repository.save(admin);
    }

    // ---------- Create and edit ----------

    /** Creates a member one level below the given one. The password is returned once and never stored as text. */
    @Transactional
    public Created create(Member parent, Form form) {
        Role role = parent.getRole().child();
        check(role != null, "A retailer cannot create members.");
        Member m = new Member();
        m.setRole(role);
        m.setParent(parent);
        fill(m, form);

        String code;
        do {
            code = role.getPrefix() + Codes.digits(6);
        } while (repository.existsByCode(code));
        String password = Codes.random(10);
        m.setCode(code);
        m.setPath(parent.getPath() + code + "/");
        m.setPasswordHash(encoder.encode(password));
        m.setMustChangePassword(true);
        return new Created(repository.save(m), password);
    }

    @Transactional
    public void update(Member me, long id, Form form) {
        Member m = manageable(me, id);
        District before = m.getDistrict();
        fill(m, form);
        repository.save(m);
        if (m.getRole() == Role.MASTER_DISTRIBUTOR && (before == null || !before.getId().equals(m.getDistrict().getId()))) {
            // Everyone below works in the same district
            repository.moveNetwork(m.getPath(), m.getDistrict(), m.getDistrict().getState());
        }
    }

    private void fill(Member m, Form form) {
        String mobile = text(form.mobile());
        String email = text(form.email());
        check(NAME.matcher(text(form.ownerName())).matches(), "Please enter the owner's full name.");
        check(text(form.shopName()).length() >= 2 && text(form.shopName()).length() <= 100, "Please enter the shop or business name.");
        check(MOBILE.matcher(mobile).matches(), "Please enter a valid 10-digit mobile number.");
        check(email.length() <= 120 && EMAIL.matcher(email).matches(), "Please enter a valid email address. The login code is sent to it.");
        check(NAME.matcher(text(form.city())).matches(), "Please enter the town or area.");
        check(PINCODE.matcher(text(form.pincode())).matches(), "Please enter a valid 6-digit PIN code.");
        check(text(form.address()).length() >= 5 && text(form.address()).length() <= 200, "Please enter the shop address.");
        check(mobile.equals(m.getUsername()) || !repository.existsByUsername(mobile), "This mobile number is already registered.");

        if (m.getRole() == Role.MASTER_DISTRIBUTOR) {
            District district = district(form.state(), form.district());
            repository.findFirstByRoleAndDistrictId(Role.MASTER_DISTRIBUTOR, district.getId())
                    .filter(other -> !other.getId().equals(m.getId()))
                    .ifPresent(other -> {
                        throw new ProblemException(district.getName() + " already has a master distributor: "
                                + other.getShopName() + " (" + other.getCode() + ").");
                    });
            m.setDistrict(district);
        } else {
            check(m.getParent().getDistrict() != null,
                    "The district of the master distributor is not set yet. The admin can set it under Edit details.");
            m.setDistrict(m.getParent().getDistrict());
        }
        m.setState(m.getDistrict().getState());
        m.setUsername(mobile);
        m.setOwnerName(text(form.ownerName()));
        m.setShopName(text(form.shopName()));
        m.setEmail(email.toLowerCase());
        m.setCity(text(form.city()));
        m.setPincode(text(form.pincode()));
        m.setAddress(text(form.address()));
    }

    /** The district with this name, or a new one with the next code of its state. */
    private District district(String stateInput, String nameInput) {
        String state = text(stateInput);
        check(STATES.containsKey(state), "Please choose the state.");
        check(NAME.matcher(text(nameInput)).matches(), "Please enter the district.");
        String name = Arrays.stream(text(nameInput).split(" "))
                .map(w -> w.substring(0, 1).toUpperCase() + w.substring(1).toLowerCase()).collect(Collectors.joining(" "));
        return districts.findByStateAndNameIgnoreCase(state, name).orElseGet(() -> {
            String last = districts.lastCode(state);
            int next = last == null ? 1 : Integer.parseInt(last.substring(2)) + 1;
            return districts.save(new District(STATES.get(state) + String.format("%03d", next), name, state));
        });
    }

    // ---------- Find ----------

    /** A member of my own network. Anyone else looks the same as a wrong link. */
    public Member find(Member me, long id) {
        return repository.findWithParentById(id).filter(me::isAbove)
                .orElseThrow(() -> new ProblemException("This member is not in your network."));
    }

    /** The members between me and this one, from the top, for the "you are here" line. */
    public List<Member> between(Member me, Member member) {
        List<String> codes = Arrays.stream(member.getPath().substring(me.getPath().length()).split("/"))
                .filter(code -> !code.equals(member.getCode())).toList();
        return codes.isEmpty() ? List.of() : repository.findByCodeIn(codes).stream()
                .sorted(Comparator.comparingInt(m -> m.getPath().length())).toList();
    }

    // ---------- Access ----------

    public void setActive(Member me, long id, boolean active) {
        Member m = manageable(me, id);
        m.setActive(active);
        repository.save(m);
    }

    public Created resetPassword(Member me, long id) {
        Member m = manageable(me, id);
        String password = Codes.random(10);
        m.setPasswordHash(encoder.encode(password));
        m.setMustChangePassword(true);
        m.setFailedLogins(0);
        m.setLockedUntil(null);
        return new Created(repository.save(m), password);
    }

    public void setEkoUserCode(Member me, long id, String ekoUserCode) {
        Member m = find(me, id);
        check(me.getRole() == Role.ADMIN && m.getRole() == Role.RETAILER, "Only the admin can set a retailer's Eko code.");
        check(EKO_CODE.matcher(text(ekoUserCode)).matches(), "The Eko user code has only letters and numbers.");
        m.setEkoUserCode(text(ekoUserCode).isEmpty() ? null : text(ekoUserCode));
        repository.save(m);
    }

    public void changePassword(Member me, String current, String password, String repeat) {
        check(me.getRole() != Role.ADMIN, "The admin password is set with GGPAY_ADMIN_PASSWORD on the server.");
        check(current != null && encoder.matches(current, me.getPasswordHash()), "Your current password is not correct.");
        check(password != null && password.length() >= 8 && password.length() <= 64, "The new password needs 8 to 64 characters.");
        check(password.equals(repeat), "The two new passwords are not the same.");
        check(!password.equals(current), "Please choose a password different from the current one.");
        me.setPasswordHash(encoder.encode(password));
        me.setMustChangePassword(false);
        repository.save(me);
    }

    /** Only the direct parent or the admin may edit or block a member, or reset a password. */
    public boolean canManage(Member me, Member m) {
        return me.getRole() == Role.ADMIN || me.isParentOf(m);
    }

    private Member manageable(Member me, long id) {
        Member m = find(me, id);
        check(canManage(me, m), "Only the member's own " + m.getParent().getRole().getLabel() + " or the admin can do this.");
        return m;
    }

    private static String text(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ");
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new ProblemException(message);
        }
    }
}
