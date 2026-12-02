package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    @Query("SELECT u FROM AppUser u WHERE lower(u.email) = :email")
    Optional<AppUser> findByNormalizedEmail(String email);
}
