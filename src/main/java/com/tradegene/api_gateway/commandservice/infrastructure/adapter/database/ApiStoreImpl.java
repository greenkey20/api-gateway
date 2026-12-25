package com.tradegene.api_gateway.commandservice.infrastructure.adapter.database;

import com.tradegene.api_gateway.commandservice.application.ports.out.ApiStore;
import com.tradegene.api_gateway.commandservice.domain.code.Code;
import com.tradegene.api_gateway.commandservice.domain.model.Api;
import com.tradegene.api_gateway.exception.DomainException;
import com.tradegene.api_gateway.exception.ErrorInfo;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/** 감사 칸을 채워 저장함. 컨테이너 시간대와 관계없이 UTC 시각을 씀. */
@Component
@RequiredArgsConstructor
public class ApiStoreImpl implements ApiStore {

    private final ApiRepository apiRepository;

    @Override
    public Mono<Api> save(Api api, String employeeNumber) {
        // 검사에서 던진 예외도 오류 신호가 되고, 시각도 구독할 때 정해지게 defer 안에서 부름
        return Mono.defer(() -> {
            _checkEmployeeNumber(employeeNumber);

            return apiRepository.save(_setApi(api, employeeNumber));
        });
    }

    // 넘긴 객체를 직접 고치지 않고 복사해서 저장함: 저장이 실패해도 넘긴 객체에 번호나 감사 칸이 남지 않음
    private Api _setApi(Api api, String employeeNumber) {
        // DB timestamp가 마이크로초까지라 맞춰 자름 → 돌려준 객체와 다시 조회한 값이 같음
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

        Api saving = new Api();
        BeanUtils.copyProperties(api, saving);
        if (saving.getApiId() == null) {
            saving.setCancelYn(Code.NO);
            saving.setCreatedBy(employeeNumber);
            saving.setCreatedAt(now);
        } else {
            _checkCancelYn(saving.getCancelYn());
        }
        saving.setLastModifiedBy(employeeNumber);
        saving.setLastModifiedAt(now);
        return saving;
    }

    // 다른 값으로 대신하지 않고 거절함
    private void _checkEmployeeNumber(String employeeNumber) {
        if (employeeNumber == null || employeeNumber.isBlank()) {
            throw new DomainException(ErrorInfo.ERROR_0001, "사번");
        }
    }

    // 표에 CHECK 제약이 없음. 다른 값이 들어가면 활성 행 중복 방지(cancel_yn = 'N' 부분 유일 인덱스)에서 빠짐
    private void _checkCancelYn(String cancelYn) {
        if (!Code.YES.equals(cancelYn) && !Code.NO.equals(cancelYn)) {
            throw new DomainException(ErrorInfo.ERROR_0003, "취소 여부");
        }
    }
}
