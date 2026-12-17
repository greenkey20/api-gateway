FROM eclipse-temurin:17.0.21.1_2-jre-noble as jre
VOLUME /tmp
COPY ./build/libs/api_gateway-1.0.0.jar /app/api_gateway.jar
ENTRYPOINT ["java","-jar","/app/api_gateway.jar"]