# =============================
# BUILD STAGE
# =============================
FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /build

# Copy pom first (better caching)
COPY pom.xml ./
RUN mvn dependency:go-offline -B || true

# Copy source
COPY src ./src

# Build jar
RUN mvn clean package -DskipTests -B


# =============================
# RUNTIME STAGE
# =============================
FROM eclipse-temurin:21-jre

WORKDIR /app

# Install Tesseract OCR + English language
RUN apt-get update && \
    apt-get install -y --no-install-recommends \
        tesseract-ocr \
        tesseract-ocr-eng \
        ca-certificates \
        && rm -rf /var/lib/apt/lists/*

# 🔥 FIX: Correct tessdata path for Debian (Tesseract 5)
ENV TESSDATA_PREFIX=/usr/share/tesseract-ocr/5/tessdata

# Optional: verify install during build
RUN tesseract --version && \
    tesseract --list-langs

# Copy built jar
COPY --from=build /build/target/*.jar /app/app.jar

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/app.jar"]