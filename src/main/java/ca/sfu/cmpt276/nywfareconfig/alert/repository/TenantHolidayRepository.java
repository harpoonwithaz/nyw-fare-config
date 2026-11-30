package ca.sfu.cmpt276.nywfareconfig.alert.repository;

import ca.sfu.cmpt276.nywfareconfig.alert.model.TenantHoliday;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TenantHolidayRepository extends JpaRepository<TenantHoliday, Long> {
    List<TenantHoliday> findByTenantCodeOrderByDateAsc(String tenantCode);

    Optional<TenantHoliday> findByIdAndTenantCode(Long id, String tenantCode);
}
