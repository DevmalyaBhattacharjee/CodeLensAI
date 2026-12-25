package com.codelensai.backend.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.codelensai.backend.entity.User;


public interface UserRepository extends JpaRepository<User, UUID> {
    
    Optional<User> findByGithubId(Long githubId);

}
