# java17-webapp

Small interactive **Task & Notes Board** web application built using **only Java 17** (`com.sun.net.httpserver.HttpServer`, `java.net.http.HttpClient`, records, switch expressions, and zero external runtime or test dependencies).

## Run

### Option 1: Using `javac` and `java` directly (JDK 17+)

```bash
javac --release 17 -d out/main $(find src/main/java -name "*.java")
cp -r src/main/resources/* out/main/
java -cp out/main com.example.java17webapp.WebApplication
```

On Windows PowerShell:

```powershell
$sources = Get-ChildItem -Path src/main/java -Recurse -Filter *.java | ForEach-Object { $_.FullName }
javac --release 17 -d out/main $sources
Copy-Item -Path src/main/resources/* -Destination out/main -Recurse -Force
java -cp out/main com.example.java17webapp.WebApplication
```

### Option 2: Using Maven

```bash
mvn package
java -jar target/java17-webapp-1.0.0.jar
```

Open http://localhost:8080 (or pass a custom port as the first argument or `PORT` environment variable).

## Features & Endpoints

- `GET /` — Interactive Task & Notes Board web UI (create tasks/notes, toggle completion, inline edit, priority & tags, live search, filter tabs, clear completed).
- `GET /api/health` — Runtime and Java version check.
- `GET /api/items?kind=TASK|NOTE&status=open|done&q=...&tag=...` — Filtered items, tag list, and board stats.
- `POST /api/items` — Create a task or note.
- `POST /api/items/{id}/toggle` — Toggle task completion.
- `PATCH /api/items/{id}` — Update item fields.
- `DELETE /api/items/{id}` — Delete an item.
- `DELETE /api/items/completed` — Remove all completed tasks.

## Run Tests (Pure Java 17)

```powershell
$mainSources = Get-ChildItem -Path src/main/java -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$testSources = Get-ChildItem -Path src/test/java -Recurse -Filter *.java | ForEach-Object { $_.FullName }
javac --release 17 -d out/test $mainSources $testSources
Copy-Item -Path src/main/resources/* -Destination out/test -Recurse -Force
java -ea -cp out/test com.example.java17webapp.WebAppTest
```
