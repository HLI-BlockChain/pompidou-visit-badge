package com.study.pompidou.repo

import org.springframework.data.jpa.repository.JpaRepository

interface BadgeRecordRepository : JpaRepository<BadgeRecordEntity, String>
