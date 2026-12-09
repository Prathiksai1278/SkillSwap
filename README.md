# SkillSwap – Peer-to-Peer Skill Exchange

A small full-stack hiring-assessment project built with **HTML, CSS, JavaScript, Java, JDBC and MySQL**.

Users list skills they can teach and skills they want to learn. SkillSwap finds **mutual matches** and lets users send, accept, reject and complete exchange requests.

## Features
- Register and log in (passwords hashed with BCrypt)
- Add/remove teaching skills and learning interests
- Discover mutual skill matches using SQL `EXISTS` queries
- Send and manage exchange requests
- MySQL relational schema with primary/foreign keys
- Responsive HTML/CSS interface and JavaScript fetch/API calls

## Requirements
- JDK 17+
- Maven 3.8+
- MySQL 8+

## Setup
1. Start MySQL.
2. Run `database/schema.sql` in MySQL Workbench or the MySQL command line. This creates the `skillswap` database and sample skills.
3. Configure database credentials. Defaults are `jdbc:mysql://localhost:3306/skillswap`, user `root`, empty password. To override, set environment variables:
   - `DB_URL`
   - `DB_USER`
   - `DB_PASS`
4. Open a terminal in this project folder and build:
   ```bash
   mvn clean package
   ```
5. Run:
   ```bash
   java -jar target/skillswap-1.0.0-jar-with-dependencies.jar
   ```
6. Open **http://localhost:8080**.

## Try it
- Register two different accounts in separate browsers or one normal and one private window.
- Account A: add `Java` under **I can teach** and `UI/UX Design` under **I want to learn**.
- Account B: add `UI/UX Design` under **I can teach** and `Java` under **I want to learn**.
- Refresh matches. Each account should see the other as a mutual match.
- Send a request and test accept/reject/completion.

## Main database tables
- `users`: account details and password hash
- `skills`: master list of skills
- `user_skills`: many-to-many teaching skills
- `learning_interests`: many-to-many learning interests
- `exchange_requests`: exchange workflow and status
- `feedback`: post-exchange rating records

## Important notes
This is a learning / hiring-assessment starter project, not a production authentication system. Sessions are in-memory and expire when the server restarts; use HTTPS, CSRF protection, stronger session management, rate limiting and stricter authorization before production use. The feedback table/API is included as a foundation; the UI does not yet expose feedback submission.
