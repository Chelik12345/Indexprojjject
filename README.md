# Search Engine

A full-featured search engine application that crawls websites, indexes their content using lemmatization, and provides intelligent search with relevance ranking.

## Description

This search engine is designed to index multiple websites and perform fast, relevant searches across their content. It uses advanced text processing techniques including Russian morphology analysis (lemmatization) to provide high-quality search results even when query words are in different grammatical forms.

### Key Features

- **Web Crawling**: Multi-threaded website crawler using ForkJoinPool for parallel page processing
- **Lemmatization**: Advanced text analysis using Apache Lucene Morphology for Russian and English languages
- **Indexing**: Automatic page indexing with lemma extraction and frequency calculation
- **Search**: Intelligent search with relevance ranking and snippet generation
- **REST API**: Complete API for indexing management and search operations
- **Web Interface**: User-friendly web interface for search and administration

## Technology Stack

### Backend
- **Java 17** - Programming language
- **Spring Boot 2.7.1** - Application framework
- **Spring Data JPA** - Database ORM
- **MySQL 8.0.33** - Database
- **Maven** - Build and dependency management

### Libraries
- **Jsoup 1.15.3** - HTML parsing and web scraping
- **Apache Lucene Morphology 1.5** - Text lemmatization (Russian & English)
- **Lombok** - Boilerplate code reduction
- **Thymeleaf** - Template engine for web interface

### Architecture
- **Multi-threaded crawling** - ForkJoinPool for efficient parallel processing
- **Three-layer architecture** - Presentation, Business, Data Access layers
- **Repository pattern** - Spring Data JPA repositories
- **Service layer** - Business logic separation

## Database Schema

The application uses MySQL with the following main tables:

- **site** - Indexed websites information
- **page** - Crawled web pages
- **lemma** - Unique lemmas (word base forms) with frequency
- **index** - Page-lemma relationships with ranking

## API Endpoints

### Indexing Management
- `GET /api/statistics` - Get indexing statistics
- `GET /api/startIndexing` - Start full site indexing
- `GET /api/stopIndexing` - Stop indexing process
- `POST /api/indexPage?url={url}` - Index specific page

### Search
- `GET /api/search?query={text}&site={url}&offset={n}&limit={m}` - Search pages
  - `query` - Search query (required)
  - `site` - Site URL to search in (optional, searches all sites if omitted)
  - `offset` - Pagination offset (default: 0)
  - `limit` - Results per page (default: 20)

## Local Setup Instructions

### Prerequisites

1. **Java Development Kit (JDK) 17 or higher**
   - Download from [Oracle](https://www.oracle.com/java/technologies/downloads/) or [OpenJDK](https://openjdk.org/)
   - Verify installation: `java -version`

2. **MySQL Server 8.0 or higher**
   - Download from [MySQL Downloads](https://dev.mysql.com/downloads/mysql/)
   - Install and start MySQL service

3. **Maven** (optional if using IDE)
   - Download from [Apache Maven](https://maven.apache.org/download.cgi)
   - Or use IDE's built-in Maven

4. **Git**
   - Download from [Git SCM](https://git-scm.com/downloads)

### Installation Steps

#### 1. Clone the Repository

```bash
git clone https://github.com/YOUR_USERNAME/search-engine.git
cd search-engine
```

#### 2. Create MySQL Database

Connect to MySQL and create database:

```sql
CREATE DATABASE search_engine CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

Optionally, create a dedicated user:

```sql
CREATE USER 'searchengine'@'localhost' IDENTIFIED BY 'your_password';
GRANT ALL PRIVILEGES ON search_engine.* TO 'searchengine'@'localhost';
FLUSH PRIVILEGES;
```

#### 3. Configure Maven Settings (for Lemmatization Libraries)

Create or edit `settings.xml` file in your Maven directory:
- **Windows**: `C:\Users\<YourUsername>\.m2\settings.xml`
- **Linux/macOS**: `~/.m2/settings.xml`

Add the following configuration:

```xml
<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0"
          xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
          xsi:schemaLocation="http://maven.apache.org/SETTINGS/1.0.0
          https://maven.apache.org/xsd/settings-1.0.0.xsd">
  <servers>
    <server>
      <id>skillbox-gitlab</id>
      <configuration>
        <httpHeaders>
          <property>
            <name>Private-Token</name>
            <value>wtb5axJDFX9Vm_W1Lexg</value>
          </property>
        </httpHeaders>
      </configuration>
    </server>
  </servers>
</settings>
```

#### 4. Clear Maven Cache (Important!)

Delete the local repository cache to ensure clean dependency download:
- **Windows**: `C:\Users\<YourUsername>\.m2\repository`
- **Linux/macOS**: `~/.m2/repository`

#### 5. Configure Application

Edit `src/main/resources/application.yaml`:

```yaml
spring:
  datasource:
    username: root          # Your MySQL username
    password: root          # Your MySQL password
    url: jdbc:mysql://localhost:3306/search_engine?useSSL=false&requireSSL=false&allowPublicKeyRetrieval=true

indexing-settings:
  sites:
    - url: http://www.playback.ru
      name: PlayBack.Ru
    - url: https://volochek.life
      name: Волочёк.life
  user-agent: HeliontSearchBot/1.0
  referrer: http://www.google.com
```

Update database credentials and add websites you want to index.

#### 6. Build the Project

Using Maven:

```bash
mvn clean install
```

Or using Maven Wrapper (if available):

```bash
./mvnw clean install
```

#### 7. Run the Application

Using Maven:

```bash
mvn spring-boot:run
```

Or run the JAR file:

```bash
java -jar target/search-engine-1.0.0.jar
```

Or use your IDE (IntelliJ IDEA, Eclipse, VS Code):
- Open project
- Run `Application.java` main class

#### 8. Access the Application

Open your browser and navigate to:
- **Web Interface**: http://localhost:8080/
- **API Statistics**: http://localhost:8080/api/statistics

## Usage

### Starting Indexing

1. Open web interface at http://localhost:8080/
2. Click "START INDEXING" button
3. Wait for indexing to complete (status will show "INDEXED")

Or use API:

```bash
curl http://localhost:8080/api/startIndexing
```

### Searching

Enter search query in the web interface search box, or use API:

```bash
curl "http://localhost:8080/api/search?query=поисковый%20запрос"
```

Search within specific site:

```bash
curl "http://localhost:8080/api/search?query=текст&site=http://www.playback.ru"
```

### Indexing Single Page

```bash
curl -X POST "http://localhost:8080/api/indexPage?url=http://www.playback.ru/about"
```

## Configuration

### Adding Sites to Index

Edit `application.yaml` and add sites to the `indexing-settings.sites` list:

```yaml
indexing-settings:
  sites:
    - url: https://example.com
      name: Example Site
    - url: https://another-site.com
      name: Another Site
```

### Adjusting Search Parameters

In `SearchService.java`, you can adjust:
- `FREQUENCY_THRESHOLD` - Filter too common words (default: 0.8 = 80%)
- `SNIPPET_LENGTH` - Snippet text length (default: 250 characters)

## Project Structure

```
search-engine/
├── src/main/
│   ├── java/searchengine/
│   │   ├── config/          # Configuration classes
│   │   ├── controllers/     # REST controllers
│   │   ├── dto/            # Data Transfer Objects
│   │   ├── model/          # JPA entities
│   │   ├── repository/     # Spring Data repositories
│   │   ├── services/       # Business logic
│   │   └── Application.java
│   └── resources/
│       ├── static/         # CSS, JS, fonts
│       ├── templates/      # HTML templates
│       └── application.yaml
├── pom.xml
└── README.md
```

## Troubleshooting

### Maven Dependency Issues

If you get 401 Unauthorized error:
1. Verify `settings.xml` is in correct location
2. Check token value is correct
3. Clear Maven cache and retry

### Database Connection Errors

1. Verify MySQL is running: `mysql -u root -p`
2. Check database exists: `SHOW DATABASES;`
3. Verify credentials in `application.yaml`

### Port Already in Use

If port 8080 is busy, change it in `application.yaml`:

```yaml
server:
  port: 8081
```

## Performance Tips

- Adjust crawl delay in `SiteCrawlerTask.java` (default: 150ms)
- Use dedicated MySQL server for production
- Increase JVM heap size for large sites: `java -Xmx2g -jar app.jar`

## License

This project is developed as part of educational program.

## Author

Your Name - [Your GitHub Profile](https://github.com/YOUR_USERNAME)

## Acknowledgments

- Spring Boot team for excellent framework
- Apache Lucene team for morphology libraries
- Skillbox for educational support
