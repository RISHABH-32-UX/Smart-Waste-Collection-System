package com.capstone.smartwaste.complaint;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ComplaintService {
  private final JdbcTemplate jdbc;
  private final long cooldownHours;

  public ComplaintService(JdbcTemplate jdbc, @Value("${app.complaints.cooldown-hours:24}") long cooldownHours) {
    this.jdbc = jdbc;
    this.cooldownHours = Math.max(1, cooldownHours);
  }

  @Transactional
  public ComplaintView create(UUID citizenId, CreateComplaint request) {
    // A report within 50 metres of an active report is treated as the same incident.
    // The caller receives the shared incident rather than creating another work item.
    OffsetDateTime cooldownCutoff = OffsetDateTime.now().minusHours(cooldownHours);
    List<UUID> recentComplaints = jdbc.query("""
        select id from complaints
        where status not in ('CLOSED','REJECTED','CANCELLED')
          and ST_DWithin(location, ST_SetSRID(ST_MakePoint(?,?),4326)::geography, 50)
          and created_at > ?
        order by created_at desc
        limit 1 for update
        """, (rs, row) -> rs.getObject("id", UUID.class), request.longitude(), request.latitude(), cooldownCutoff);

    if (!recentComplaints.isEmpty()) {
      UUID existingId = recentComplaints.get(0);
      jdbc.update("update complaints set status='SUPERVISION_REVIEW',updated_at=now(),version=version+1 where id=? and status='PENDING_VERIFICATION'",
        existingId);
      for (UUID assetId : request.beforeAssetIds()) {
        int owned = jdbc.queryForObject("select count(*) from media_assets where id=? and owner_id=?", Integer.class, assetId, citizenId);
        if (owned != 1) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Image is not owned by current user");
        jdbc.update("insert into complaint_media(complaint_id,asset_id,kind) values (?,?,'BEFORE') on conflict do nothing", existingId, assetId);
      }
      audit(citizenId, "COMPLAINT_DUPLICATE_ROUTED", "COMPLAINT", existingId);
      // This is intentionally privileged: duplicate reporters are allowed to see the
      // shared incident's non-PII public details, but not the reporter detail endpoint.
      return find(existingId, citizenId, true);
    }

    UUID id = UUID.randomUUID();
    jdbc.update("""
        insert into complaints(id,citizen_id,status,description,location)
        values (?,?,'PENDING_VERIFICATION',?, ST_SetSRID(ST_MakePoint(?,?),4326)::geography)
        """, id, citizenId, request.description(), request.longitude(), request.latitude());
    for (UUID assetId : request.beforeAssetIds()) {
      int owned = jdbc.queryForObject("select count(*) from media_assets where id=? and owner_id=?", Integer.class, assetId, citizenId);
      if (owned != 1) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Image is not owned by current user");
      jdbc.update("insert into complaint_media(complaint_id,asset_id,kind) values (?,?,'BEFORE')", id, assetId);
    }
    audit(citizenId, "COMPLAINT_CREATED", "COMPLAINT", id);
    return find(id, citizenId, false);
  }

  public List<ComplaintView> listMine(UUID citizenId) {
    return jdbc.query("""
      select id,status,description,ST_Y(location::geometry) latitude,ST_X(location::geometry) longitude,
             ai_severity,created_at,updated_at from complaints where citizen_id=? order by created_at desc
      """, (rs, row) -> view(rs), citizenId);
  }

  public List<ComplaintView> verificationQueue() {
    return jdbc.query("""
      select id,status,description,ST_Y(location::geometry) latitude,ST_X(location::geometry) longitude,
             ai_severity,created_at,updated_at from complaints
      where status='PENDING_VERIFICATION' or status='SUPERVISION_REVIEW' order by created_at asc
      """, (rs, row) -> view(rs));
  }

  /** Verified complaints remain here until the supervisor assigns or queues a task. */
  public List<ComplaintView> assignmentReady() {
    return jdbc.query("""
      select id,status,description,ST_Y(location::geometry) latitude,ST_X(location::geometry) longitude,
             ai_severity,created_at,updated_at from complaints
      where status='VERIFIED' order by created_at asc
      """, (rs, row) -> view(rs));
  }

  public ComplaintView find(UUID id, UUID actorId, boolean privileged) {
    List<ComplaintView> rows = jdbc.query("""
      select id,status,description,ST_Y(location::geometry) latitude,ST_X(location::geometry) longitude,
             ai_severity,created_at,updated_at from complaints where id=? and (? or citizen_id=?)
      """, (rs, row) -> view(rs), id, privileged, actorId);
    if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Complaint not found");
    return rows.get(0);
  }

  /** Full evidence package used by the supervisor before verification or task allocation. */
  public ComplaintDetail detailForSupervisor(UUID complaintId) {
    List<ComplaintDetail> details = jdbc.query("""
      select c.id,c.status,c.description,ST_Y(c.location::geometry) latitude,ST_X(c.location::geometry) longitude,
             c.ai_severity,c.created_at,c.updated_at,
             u.full_name reporter_name,u.email reporter_email,u.phone reporter_phone
      from complaints c join app_users u on u.id=c.citizen_id
      where c.id=?
      """, (rs, row) -> new ComplaintDetail(
        view(rs), new Reporter(rs.getString("reporter_name"), rs.getString("reporter_email"), rs.getString("reporter_phone")), List.of()), complaintId);
    if (details.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Complaint not found");
    List<ComplaintMedia> media = jdbc.query("""
      select m.id,m.original_name,m.content_type,m.size_bytes,cm.kind
      from complaint_media cm join media_assets m on m.id=cm.asset_id
      where cm.complaint_id=? order by case cm.kind when 'BEFORE' then 1 else 2 end,m.created_at
      """, (rs, row) -> new ComplaintMedia(UUID.fromString(rs.getString("id")), rs.getString("original_name"),
        rs.getString("content_type"), rs.getLong("size_bytes"), rs.getString("kind")), complaintId);
    ComplaintDetail detail = details.get(0);
    return new ComplaintDetail(detail.complaint(), detail.reporter(), media);
  }

  @Transactional
  public ComplaintView verify(UUID complaintId, UUID supervisorId, boolean approved, String severity) {
    int updated = jdbc.update("""
        update complaints set status=?,ai_severity=coalesce(?,ai_severity),updated_at=now(),version=version+1
        where id=? and status in ('PENDING_VERIFICATION','SUPERVISION_REVIEW')
        """, approved ? "VERIFIED" : "REJECTED", severity, complaintId);
    if (updated != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "Complaint is no longer awaiting verification");
    audit(supervisorId, approved ? "COMPLAINT_APPROVED" : "COMPLAINT_REJECTED", "COMPLAINT", complaintId);
    return find(complaintId, supervisorId, true);
  }

  private ComplaintView view(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new ComplaintView(UUID.fromString(rs.getString("id")), rs.getString("status"), rs.getString("description"),
      rs.getDouble("latitude"), rs.getDouble("longitude"), rs.getString("ai_severity"),
      rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant());
  }
  private void audit(UUID actorId, String action, String entityType, UUID entityId) {
    jdbc.update("insert into audit_logs(actor_id,action,entity_type,entity_id) values(?,?,?,?)", actorId, action, entityType, entityId);
  }
  public record CreateComplaint(String description, double latitude, double longitude, List<UUID> beforeAssetIds) { }
  public record ComplaintView(UUID id, String status, String description, double latitude, double longitude,
                              String severity, Instant createdAt, Instant updatedAt) { }
  public record Reporter(String fullName, String email, String phone) { }
  public record ComplaintMedia(UUID id, String filename, String contentType, long sizeBytes, String kind) { }
  public record ComplaintDetail(ComplaintView complaint, Reporter reporter, List<ComplaintMedia> media) { }
}
