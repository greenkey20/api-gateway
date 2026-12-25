package com.tradegene.api_gateway.base;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.InsertOnlyProperty;

import java.time.LocalDateTime;

/**
 * 엔티티의 등록/수정 기록 칸 (starter BaseEntity와 같은 이름과 칸, starter 의존 없음).
 * 저장 직전에 Spring Data가 채움 (AuditConfig). 코드가 직접 쓰지 못하게 setter와 빌더를 두지 않음. 시각은 한국 시각.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BaseEntity {

    // 등록할 때만 저장되고 수정할 때는 UPDATE 문에서 빠짐
    @CreatedBy
    @InsertOnlyProperty
    private String createdBy;               // 등록자의 로그인 아이디
    @CreatedDate
    @InsertOnlyProperty
    private LocalDateTime createdAt;        // 등록 시각

    @LastModifiedBy
    private String lastModifiedBy;          // 최종 수정자의 로그인 아이디
    @LastModifiedDate
    private LocalDateTime lastModifiedAt;   // 최종 수정 시각
}
