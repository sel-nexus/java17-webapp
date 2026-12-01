# java17-webapp

Small Spring Boot web app compiled for Java 17.

## Run

```bash
mvn spring-boot:run
```

Open http://localhost:8080

- Home page: enter a name and get a greeting.
- REST: `GET /api/hello?name=Ada` returns `{"message":"Hello, Ada"}`.

The project sets `java.version` to 17, so it builds on JDK 17 or newer and the class files target Java 17.
