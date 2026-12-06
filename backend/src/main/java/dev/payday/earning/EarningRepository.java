package dev.payday.earning;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EarningRepository extends JpaRepository<Earning, Long> {

	Optional<Earning> findByCreatorIdAndReference(long creatorId, String reference);

	List<Earning> findByCreatorId(long creatorId, Sort sort);

}
