# 1.基础镜像：带JDK21的运行时
FROM eclipse-temurin:21-jre

# 2.设置容器内的工作目录
WORKDIR /app

# 3.复制打包好的jar到容器里
COPY finance-web-0.0.1-SNAPSHOT.jar app.jar

# 4.暴露后端端口
EXPOSE 8080

# 5.启动命令：通过 JAVA_OPTS 注入内存参数（线上低配机器限制堆内存，避免 OOM）
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]