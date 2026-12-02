package com.smartgarden.backend.repository;

import com.smartgarden.backend.dto.Granularity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public class SensorStatisticsRepository {

	@PersistenceContext
	private EntityManager entityManager;

	public Object[] summary(Long deviceId, Instant from, Instant to) {
		String sql = "SELECT "
				+ "MIN(temp), AVG(temp), MAX(temp), "
				+ "MIN(air_humidity), AVG(air_humidity), MAX(air_humidity), "
				+ "MIN(soil), AVG(soil), MAX(soil), "
				+ "MIN(light), AVG(light), MAX(light), "
				+ "COUNT(*) "
				+ "FROM sensor_reading WHERE device_id = :deviceId AND recorded_at >= :fromTs AND recorded_at < :toTs";
		Query query = entityManager.createNativeQuery(sql)
				.setParameter("deviceId", deviceId)
				.setParameter("fromTs", from)
				.setParameter("toTs", to);
		return (Object[]) query.getSingleResult();
	}

	@SuppressWarnings("unchecked")
	public List<Object[]> series(Long deviceId, Instant from, Instant to, Granularity granularity, String zone) {
		String sql = "SELECT CAST(EXTRACT(EPOCH FROM date_trunc('" + granularity.unit()
				+ "', recorded_at, :zone)) AS bigint) AS bucket, "
				+ "AVG(temp), AVG(air_humidity), AVG(soil), AVG(light), COUNT(*) "
				+ "FROM sensor_reading WHERE device_id = :deviceId AND recorded_at >= :fromTs AND recorded_at < :toTs "
				+ "GROUP BY bucket ORDER BY bucket";
		Query query = entityManager.createNativeQuery(sql)
				.setParameter("zone", zone)
				.setParameter("deviceId", deviceId)
				.setParameter("fromTs", from)
				.setParameter("toTs", to);
		return query.getResultList();
	}

	@SuppressWarnings("unchecked")
	public List<Object[]> pumpRuns(Long deviceId, Instant from, Instant to) {
		String sql = "WITH ordered AS ("
				+ " SELECT entry_id, recorded_at, pump_status,"
				+ "        LAG(pump_status) OVER (ORDER BY recorded_at, entry_id) AS prev_status"
				+ " FROM sensor_reading"
				+ " WHERE device_id = :deviceId AND recorded_at >= :fromTs AND recorded_at < :toTs"
				+ "), marked AS ("
				+ " SELECT recorded_at, pump_status,"
				+ "        SUM(CASE WHEN pump_status = 1 AND COALESCE(prev_status, 0) <> 1"
				+ "                 THEN 1 ELSE 0 END) OVER (ORDER BY recorded_at, entry_id) AS run_no"
				+ " FROM ordered"
				+ ") "
				+ "SELECT CAST(EXTRACT(EPOCH FROM MIN(recorded_at) FILTER (WHERE pump_status = 1)) AS bigint) AS started, "
				+ "       CAST(EXTRACT(EPOCH FROM MAX(recorded_at) FILTER (WHERE pump_status = 1)) AS bigint) AS last_on, "
				+ "       CAST(EXTRACT(EPOCH FROM MIN(recorded_at) FILTER (WHERE pump_status IS DISTINCT FROM 1)) AS bigint) AS ended "
				+ "FROM marked WHERE run_no > 0 GROUP BY run_no ORDER BY started";
		Query query = entityManager.createNativeQuery(sql)
				.setParameter("deviceId", deviceId)
				.setParameter("fromTs", from)
				.setParameter("toTs", to);
		return query.getResultList();
	}
}
