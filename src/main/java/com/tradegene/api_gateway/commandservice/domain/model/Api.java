package com.tradegene.api_gateway.commandservice.domain.model;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.InsertOnlyProperty;
import org.springframework.data.relational.core.mapping.Table;

import java.time.LocalDateTime;

/**
 * 게이트웨이 라우트 (tagw.apis 한 행). 칸 이름은 snake_case로 자동 대응함.
 * 감사 칸과 취소 여부는 ApiStore가 저장할 때 채움. 시각은 UTC.
 */
@Data
@Table(schema = "tagw", name = "apis")
public class Api {

    @Id
    @Column("id")
    private Long apiId;                     // 라우트 번호 (DB가 매김)

    private String apiIdentification;       // 라우트 식별자 (예 API0000001)
    private String apiName;                 // 라우트 이름
    private String httpMethod;              // HTTP 메서드 (서비스 단위는 ALL)
    private String requestPath;             // 게이트웨이가 받을 요청 경로
    private String serviceName;             // 요청을 전달할 하위 서비스 이름

    private String cancelYn;                // 취소 여부 Y/N

    // 등록할 때만 저장되고 수정할 때는 UPDATE 문에서 빠짐
    @InsertOnlyProperty
    private String createdBy;               // 등록자 사번
    @InsertOnlyProperty
    private LocalDateTime createdAt;        // 등록 시각 (UTC)

    private String lastModifiedBy;          // 최종 수정자 사번
    private LocalDateTime lastModifiedAt;   // 최종 수정 시각 (UTC)
}
