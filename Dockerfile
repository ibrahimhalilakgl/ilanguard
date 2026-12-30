# syntax=docker/dockerfile:1

# ---------- 1. aşama: derleme ----------
# Testler pipeline'ın önceki aşamalarında çalışır; burada yalnızca çalıştırılabilir jar üretilir.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -ntp package -Dmaven.test.skip=true

# ---------- 2. aşama: çalışma ortamı ----------
# Derleme araçları son imaja girmez; yalnızca JRE ve jar bulunur.
FROM eclipse-temurin:21-jre-alpine

# İmajın hangi commit'ten üretildiği. Uygulama bunu /actuator/info ucunda yayımlar;
# pipeline, deploy sonrası canlı ortamda doğru sürümün çalıştığını buradan doğrular.
ARG APP_COMMIT=local

LABEL org.opencontainers.image.title="ilanguard" \
      org.opencontainers.image.source="https://github.com/ibrahimhalilakgl/ilanguard" \
      org.opencontainers.image.revision="${APP_COMMIT}"

# Uygulama root olarak çalışmaz.
RUN addgroup -S app && adduser -S app -G app
USER app
WORKDIR /app

COPY --from=build /build/target/ilanguard-*.jar app.jar

# Bellek ayarları 512 MB'lık küçük bir konteynere göredir.
ENV APP_COMMIT=${APP_COMMIT} \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:+UseSerialGC -Xss512k"

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
