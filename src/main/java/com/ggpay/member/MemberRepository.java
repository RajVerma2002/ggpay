package com.ggpay.member;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.LockModeType;

public interface MemberRepository extends JpaRepository<Member, Long> {

    interface ChildCount {
        Long getId();
        long getMembers();
    }

    @EntityGraph(attributePaths = {"parent", "district"})
    Optional<Member> findByUsername(String username);

    /** Login with the mobile number or the member ID. */
    @Query("select m from Member m where m.username = :login or m.code = upper(:login)")
    Optional<Member> findByLogin(String login);

    @EntityGraph(attributePaths = {"parent", "parent.district", "district"})
    Optional<Member> findWithParentById(Long id);

    List<Member> findByCodeIn(Collection<String> codes);

    @EntityGraph(attributePaths = "district")
    List<Member> findByParentIdOrderByShopName(Long parentId);

    Optional<Member> findFirstByRoleAndDistrictId(Role role, Long districtId);

    @Query("select m.parent.id as id, count(m) as members from Member m where m.parent.id in :ids group by m.parent.id")
    List<ChildCount> countChildren(Collection<Long> ids);

    @Query("select m.parent.parent.id as id, count(m) as members from Member m where m.parent.parent.id in :ids group by m.parent.parent.id")
    List<ChildCount> countGrandchildren(Collection<Long> ids);

    @Modifying
    @Query("update Member m set m.district = :district, m.state = :state where m.path like concat(:path, '%')")
    void moveNetwork(String path, District district, String state);

    Optional<Member> findFirstByRole(Role role);

    boolean existsByUsername(String username);

    boolean existsByCode(String code);

    /** Reads the members and holds them until the transaction ends. Always in id order, so two transfers cannot block each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Member m where m.id in :ids order by m.id")
    List<Member> lock(Collection<Long> ids);

    @Modifying
    @Query("update Member m set m.balance = :balance where m.id = :id")
    void setBalance(Long id, BigDecimal balance);

    @Transactional
    @Modifying
    @Query("update Member m set m.failedLogins = m.failedLogins + 1 where m.username = :login or m.code = upper(:login)")
    void countFailedLogin(String login);

    @Transactional
    @Modifying
    @Query("update Member m set m.failedLogins = 0, m.lockedUntil = :until where m.failedLogins >= :limit")
    void lockAfter(int limit, LocalDateTime until);

    @Transactional
    @Modifying
    @Query("update Member m set m.failedLogins = 0, m.lockedUntil = null where m.username = :username")
    void clearFailedLogins(String username);

    /**
     * Members strictly below "path". Role and active may be null for "all"; q matches the name, shop, mobile,
     * member ID, town, PIN code, and the name or code of the district.
     */
    @EntityGraph(attributePaths = {"parent", "district"})
    @Query("""
            select m from Member m left join m.district d where m.path like concat(:path, '_%')
              and (:role is null or m.role = :role) and (:active is null or m.active = :active)
              and (:q = '' or m.username = :q or m.code = upper(:q) or m.pincode = :q or d.code = upper(:q)
                   or lower(m.ownerName) like lower(concat('%', :q, '%')) or lower(m.shopName) like lower(concat('%', :q, '%'))
                   or lower(m.city) like lower(concat('%', :q, '%')) or lower(d.name) like lower(concat('%', :q, '%')))
            order by length(m.path), m.shopName, m.id""")
    Page<Member> search(String path, Role role, Boolean active, String q, Pageable pageable);

    long countByPathStartingWithAndRole(String path, Role role);

    long countByPathStartingWithAndRoleAndActiveTrue(String path, Role role);

    @Query("select coalesce(sum(m.balance), 0) from Member m where m.path like concat(:path, '%') and m.role <> com.ggpay.member.Role.ADMIN")
    BigDecimal balanceOfNetwork(String path);

    List<Member> findTop5ByParentIdAndActiveTrueAndBalanceLessThanOrderByBalance(Long parentId, BigDecimal limit);
}
