package org.aals.family.chore.core.data.mapper

import org.aals.family.chore.core.data.local.entity.BehaviorEntity
import org.aals.family.chore.core.data.remote.dto.BehaviorDto
import org.aals.family.chore.core.domain.model.BehaviorItem

fun BehaviorDto.toEntity() = BehaviorEntity(id, familyId, name, points, createdAt)

fun BehaviorEntity.toBehaviorItem() = BehaviorItem(id, familyId, name, points, createdAt)

fun BehaviorItem.toEntity() = BehaviorEntity(id, familyId, name, points, createdAt)

fun BehaviorItem.toDto() = BehaviorDto(id, familyId, name, points, createdAt)
