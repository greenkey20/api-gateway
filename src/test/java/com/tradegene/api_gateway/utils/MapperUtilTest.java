package com.tradegene.api_gateway.utils;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 값 복사: starter MapperUtil과 같은 동작. */
class MapperUtilTest {

    public static class Source {

        public String getName() {
            return "a";
        }

        public Long getCount() {
            return 1L;
        }

        public String getOther() {
            return "b";
        }
    }

    public static class Target {

        private String name;

        private String count;

        private String added;

        public void setName(String name) {
            this.name = name;
        }

        public void setCount(String count) {
            this.count = count;
        }

        public void setAdded(String added) {
            this.added = added;
        }
    }

    public static class FailingTarget {

        public void setName(String name) {
            throw new IllegalStateException("test");
        }
    }

    static class NoDefaultConstructor {
        NoDefaultConstructor(String name) {
        }
    }

    @Test
    @DisplayName("이름과 형이 같은 칸만 복사하고, 형이 다르거나 한쪽에만 있는 칸은 비워 둠")
    void 같은_칸만_복사() {
        Target target = MapperUtil.copyProperties(new Source(), Target.class);

        assertThat(target.name).isEqualTo("a");
        assertThat(target.count).isNull();
        assertThat(target.added).isNull();
    }

    @Test
    @DisplayName("원본이 null이면 빈 객체")
    void 원본_없음() {
        Target target = MapperUtil.copyProperties(null, Target.class);

        assertThat(target).isNotNull();
        assertThat(target.name).isNull();
    }

    @Test
    @DisplayName("복사하다 오류가 나면 예외를 던지지 않고 그때까지의 객체를 돌려줌. 객체를 만들지 못하면 null")
    void 오류는_넘김() {
        assertThat(MapperUtil.copyProperties(new Source(), FailingTarget.class)).isNotNull();
        assertThat(MapperUtil.copyProperties(new Source(), NoDefaultConstructor.class)).isNull();
    }

    @Test
    @DisplayName("있는 객체에 복사: 같은 칸만 덮어쓰고 나머지 칸은 그대로 둠. 넘긴 객체를 그대로 돌려줌")
    void 있는_객체에_복사() {
        Target target = new Target();
        target.setName("전");
        target.setAdded("그대로");

        assertThat(MapperUtil.copyProperties(new Source(), target)).isSameAs(target);

        assertThat(target.name).isEqualTo("a");
        assertThat(target.added).isEqualTo("그대로");
    }

    @Test
    @DisplayName("있는 객체에 복사: 원본이 null이거나 복사하다 오류가 나도 넘긴 객체를 그대로 돌려줌")
    void 있는_객체에_복사하다_오류() {
        Target target = new Target();
        target.setName("전");
        FailingTarget failing = new FailingTarget();

        assertThat(MapperUtil.copyProperties(null, target)).isSameAs(target);
        assertThat(target.name).isEqualTo("전");
        assertThat(MapperUtil.copyProperties(new Source(), failing)).isSameAs(failing);
    }
}
