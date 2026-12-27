package com.tradegene.api_gateway.utils;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;

import java.lang.reflect.Constructor;

/** 이름과 형이 같은 칸을 복사함 (starter MapperUtil과 같은 이름과 동작, starter 의존 없음). 쓰는 메서드만 둠. */
@Slf4j
public class MapperUtil {

    /** 이름이나 형이 다른 칸은 비어 있고, 복사하다 난 오류는 로그만 남기고 넘김 (ADR-018) → 받은 쪽이 필수 값을 검사함 */
    @SuppressWarnings("unchecked")
    public static <T> T copyProperties(Object source, Class<T> targetType) {
        Object target = null;

        try {
            Constructor<?> constructor = targetType.getDeclaredConstructor();
            constructor.setAccessible(true);
            target = constructor.newInstance();

            if (source == null) {
                return (T) target;
            }

            BeanUtils.copyProperties(source, target);
        } catch (Exception ex) {
            log.error(ex.getMessage());
        }

        return (T) target;
    }

    /** 있는 객체에 덮어씀. 원본에 없는 칸은 그대로 두고, 넘긴 객체를 돌려줌. 오류는 위와 같이 넘김 */
    public static Object copyProperties(Object source, Object target) {
        try {
            if (source == null) {
                return target;
            }

            BeanUtils.copyProperties(source, target);
        } catch (Exception ex) {
            log.error(ex.getMessage());
        }

        return target;
    }
}
