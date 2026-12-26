package com.hortifruti.sl.hortifruti.repository.user;

import com.hortifruti.sl.hortifruti.model.user.LoginAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LoginAuditLogRepository extends JpaRepository<LoginAuditLog, Long> {}
