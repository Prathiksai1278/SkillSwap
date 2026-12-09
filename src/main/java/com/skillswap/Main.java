package com.skillswap;

import com.google.gson.*;
import com.sun.net.httpserver.*;
import org.mindrot.jbcrypt.BCrypt;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

public class Main {
    static final Gson gson = new Gson();
    static final Map<String,Integer> sessions = new ConcurrentHashMap<>();
    static final String URL = System.getenv().getOrDefault("DB_URL","jdbc:mysql://localhost:3306/skillswap");
    static final String DB_USER = System.getenv().getOrDefault("DB_USER","root");
    static final String DB_PASS = System.getenv().getOrDefault("DB_PASS","");

    static Connection db() throws SQLException { return DriverManager.getConnection(URL, DB_USER, DB_PASS); }
    static String body(HttpExchange x) throws IOException { return new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8); }
    static JsonObject json(String s) { try { return JsonParser.parseString(s).getAsJsonObject(); } catch(Exception e) { return new JsonObject(); } }
    static void send(HttpExchange x, int code, Object value) throws IOException {
        byte[] b = (value instanceof String ? (String)value : gson.toJson(value)).getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");
        x.getResponseHeaders().set("Access-Control-Allow-Origin","*");
        x.sendResponseHeaders(code,b.length); x.getResponseBody().write(b); x.close();
    }
    static void ok(HttpExchange x,Object o) throws IOException { send(x,200,o); }
    static void error(HttpExchange x,int c,String m) throws IOException { JsonObject j=new JsonObject();j.addProperty("error",m);send(x,c,j); }
    static int user(HttpExchange x) {
        String c=x.getRequestHeaders().getFirst("Cookie"); if(c==null)return 0;
        for(String part:c.split(";")) { String[] a=part.trim().split("=",2); if(a.length==2&&a[0].equals("sid")) return sessions.getOrDefault(a[1],0); }
        return 0;
    }
    static void require(HttpExchange x) throws IOException { if(user(x)==0) throw new IllegalStateException("Please log in first."); }
    static JsonObject obj(ResultSet r) throws SQLException {
        JsonObject j=new JsonObject(); ResultSetMetaData m=r.getMetaData();
        for(int i=1;i<=m.getColumnCount();i++){Object v=r.getObject(i);String k=m.getColumnLabel(i); if(v==null)j.add(k,JsonNull.INSTANCE); else if(v instanceof Number)j.addProperty(k,(Number)v); else j.addProperty(k,v.toString());}
        return j;
    }
    static JsonArray query(String sql,Object... args) throws SQLException {
        JsonArray a=new JsonArray(); try(Connection c=db();PreparedStatement p=c.prepareStatement(sql)){for(int i=0;i<args.length;i++)p.setObject(i+1,args[i]);try(ResultSet r=p.executeQuery()){while(r.next())a.add(obj(r));}}return a;
    }
    static int update(String sql,Object... args) throws SQLException {
        try(Connection c=db();PreparedStatement p=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS)){for(int i=0;i<args.length;i++)p.setObject(i+1,args[i]);p.executeUpdate();try(ResultSet r=p.getGeneratedKeys()){return r.next()?r.getInt(1):0;}}
    }
    static void route(HttpExchange x) throws IOException {
        String path=x.getRequestURI().getPath(), method=x.getRequestMethod();
        try {
            if(method.equals("OPTIONS")){x.getResponseHeaders().set("Access-Control-Allow-Origin","*");x.getResponseHeaders().set("Access-Control-Allow-Headers","Content-Type");x.getResponseHeaders().set("Access-Control-Allow-Methods","GET,POST,PUT,DELETE,OPTIONS");x.sendResponseHeaders(204,-1);return;}
            if(path.equals("/api/register")&&method.equals("POST")){
                JsonObject b=json(body(x));String name=b.get("name").getAsString().trim(),email=b.get("email").getAsString().trim().toLowerCase(),pass=b.get("password").getAsString();
                if(name.isEmpty()||pass.length()<6) {error(x,400,"Enter a name and a password of at least 6 characters.");return;}
                int id=update("INSERT INTO users(name,email,password_hash) VALUES(?,?,?)",name,email,BCrypt.hashpw(pass,BCrypt.gensalt()));
                loginCookie(x,id);ok(x,Map.of("id",id,"name",name));return;
            }
            if(path.equals("/api/login")&&method.equals("POST")){
                JsonObject b=json(body(x));JsonArray a=query("SELECT id,name,password_hash FROM users WHERE email=?",b.get("email").getAsString().toLowerCase());
                if(a.size()==0||!BCrypt.checkpw(b.get("password").getAsString(),a.get(0).getAsJsonObject().get("password_hash").getAsString())){error(x,401,"Incorrect email or password.");return;}
                JsonObject u=a.get(0).getAsJsonObject();loginCookie(x,u.get("id").getAsInt());ok(x,Map.of("id",u.get("id").getAsInt(),"name",u.get("name").getAsString()));return;
            }
            if(path.equals("/api/logout")){String c=x.getRequestHeaders().getFirst("Cookie");if(c!=null)for(String z:c.split(";"))if(z.trim().startsWith("sid="))sessions.remove(z.trim().substring(4));x.getResponseHeaders().add("Set-Cookie","sid=; Path=/; Max-Age=0; HttpOnly; SameSite=Lax");ok(x,Map.of("success",true));return;}
            if(path.equals("/api/me")){int id=user(x);if(id==0){error(x,401,"Not logged in");return;}ok(x,query("SELECT id,name,email,bio FROM users WHERE id=?",id));return;}
            require(x); int uid=user(x);
            if(path.equals("/api/skills")&&method.equals("GET")){ok(x,query("SELECT id,name FROM skills ORDER BY name"));return;}
            if(path.equals("/api/profile")&&method.equals("GET")){ok(x,query("SELECT id,name,email,bio FROM users WHERE id=?",uid));return;}
            if(path.equals("/api/profile")&&method.equals("PUT")){JsonObject b=json(body(x));update("UPDATE users SET bio=? WHERE id=?",b.get("bio").getAsString(),uid);ok(x,Map.of("success",true));return;}
            if(path.equals("/api/my-skills")&&method.equals("GET")){
                JsonObject out=new JsonObject();out.add("teach",query("SELECT s.id,s.name FROM user_skills us JOIN skills s ON s.id=us.skill_id WHERE us.user_id=? ORDER BY s.name",uid));
                out.add("learn",query("SELECT s.id,s.name FROM learning_interests li JOIN skills s ON s.id=li.skill_id WHERE li.user_id=? ORDER BY s.name",uid));ok(x,out);return;
            }
            if(path.equals("/api/my-skills")&&method.equals("POST")){
                JsonObject b=json(body(x));String type=b.get("type").getAsString();int sid=b.get("skillId").getAsInt();
                if(type.equals("teach"))update("INSERT IGNORE INTO user_skills(user_id,skill_id) VALUES(?,?)",uid,sid);
                else if(type.equals("learn"))update("INSERT IGNORE INTO learning_interests(user_id,skill_id) VALUES(?,?)",uid,sid);
                else {error(x,400,"Invalid skill type");return;}ok(x,Map.of("success",true));return;
            }
            if(path.equals("/api/my-skills")&&method.equals("DELETE")){
                JsonObject b=json(body(x));String type=b.get("type").getAsString();String table=type.equals("teach")?"user_skills":"learning_interests";String col=type.equals("teach")?"user_id":"user_id";
                update("DELETE FROM "+table+" WHERE "+col+"=? AND skill_id=?",uid,b.get("skillId").getAsInt());ok(x,Map.of("success",true));return;
            }
            if(path.equals("/api/matches")){
                ok(x,query("""
                  SELECT DISTINCT u.id,u.name,u.bio,
                    GROUP_CONCAT(DISTINCT st.name ORDER BY st.name SEPARATOR ', ') AS teaches,
                    GROUP_CONCAT(DISTINCT sl.name ORDER BY sl.name SEPARATOR ', ') AS wants
                  FROM users u
                  JOIN user_skills us ON us.user_id=u.id
                  JOIN skills st ON st.id=us.skill_id
                  JOIN learning_interests li ON li.user_id=u.id
                  JOIN skills sl ON sl.id=li.skill_id
                  WHERE u.id<>?
                    AND EXISTS(SELECT 1 FROM learning_interests mine JOIN user_skills theirs ON theirs.skill_id=mine.skill_id WHERE mine.user_id=? AND theirs.user_id=u.id)
                    AND EXISTS(SELECT 1 FROM user_skills mine JOIN learning_interests theirs ON theirs.skill_id=mine.skill_id WHERE mine.user_id=? AND theirs.user_id=u.id)
                  GROUP BY u.id,u.name,u.bio ORDER BY u.name
                """,uid,uid,uid));return;
            }
            if(path.equals("/api/requests")&&method.equals("GET")){
                ok(x,query("""
                  SELECT er.id,er.sender_id,er.receiver_id,er.message,er.status,er.created_at,
                    su.name AS sender_name,ru.name AS receiver_name,ts.name AS teach_skill,ls.name AS learn_skill
                  FROM exchange_requests er JOIN users su ON su.id=er.sender_id JOIN users ru ON ru.id=er.receiver_id
                  JOIN skills ts ON ts.id=er.teach_skill_id JOIN skills ls ON ls.id=er.learn_skill_id
                  WHERE er.sender_id=? OR er.receiver_id=? ORDER BY er.created_at DESC
                """,uid,uid));return;
            }
            if(path.equals("/api/requests")&&method.equals("POST")){
                JsonObject b=json(body(x));int receiver=b.get("receiverId").getAsInt(),teach=b.get("teachSkillId").getAsInt(),learn=b.get("learnSkillId").getAsInt();
                if(receiver==uid){error(x,400,"You cannot request an exchange with yourself.");return;}
                int id=update("INSERT INTO exchange_requests(sender_id,receiver_id,teach_skill_id,learn_skill_id,message) VALUES(?,?,?,?,?)",uid,receiver,teach,learn,b.has("message")?b.get("message").getAsString():"");
                ok(x,Map.of("id",id,"success",true));return;
            }
            if(path.matches("/api/requests/\\d+")&&method.equals("PUT")){
                int id=Integer.parseInt(path.substring(path.lastIndexOf('/')+1));JsonObject b=json(body(x));String status=b.get("status").getAsString();
                if(!List.of("ACCEPTED","REJECTED","COMPLETED").contains(status)){error(x,400,"Invalid status");return;}
                int n=update("UPDATE exchange_requests SET status=? WHERE id=? AND (receiver_id=? OR sender_id=?)",status,id,uid,uid);
                if(n==0){error(x,404,"Request not found.");return;}ok(x,Map.of("success",true));return;
            }
            if(path.equals("/api/feedback")&&method.equals("POST")){
                JsonObject b=json(body(x));int rating=b.get("rating").getAsInt();if(rating<1||rating>5){error(x,400,"Rating must be 1 to 5.");return;}
                update("INSERT INTO feedback(request_id,reviewer_id,rating,comment) SELECT id,?,?,? FROM exchange_requests WHERE id=? AND status='COMPLETED' AND (sender_id=? OR receiver_id=?)",
                    uid,rating,b.has("comment")?b.get("comment").getAsString():"",b.get("requestId").getAsInt(),uid,uid);ok(x,Map.of("success",true));return;
            }
            error(x,404,"Endpoint not found.");
        } catch(IllegalStateException e){error(x,401,e.getMessage());}
          catch(SQLIntegrityConstraintViolationException e){error(x,409,"This record already exists or violates a database rule.");}
          catch(Exception e){e.printStackTrace();error(x,500,"Server error. Check the console and database configuration.");}
    }
    static void loginCookie(HttpExchange x,int id){String token=UUID.randomUUID().toString();sessions.put(token,id);x.getResponseHeaders().add("Set-Cookie","sid="+token+"; Path=/; HttpOnly; SameSite=Lax");}
    public static void main(String[] args)throws Exception{
        HttpServer server=HttpServer.create(new InetSocketAddress(8080),0);
        server.createContext("/api",Main::route);
        server.createContext("/",x->{try{String p=x.getRequestURI().getPath();if(p.equals("/"))p="/index.html";Path f=Path.of("src/main/resources/public"+p).normalize();Path root=Path.of("src/main/resources/public").toAbsolutePath().normalize();if(!f.toAbsolutePath().normalize().startsWith(root)||!Files.exists(f)){x.sendResponseHeaders(404,-1);return;}String type=p.endsWith(".css")?"text/css":p.endsWith(".js")?"application/javascript":"text/html";byte[] data=Files.readAllBytes(f);x.getResponseHeaders().set("Content-Type",type+"; charset=utf-8");x.sendResponseHeaders(200,data.length);x.getResponseBody().write(data);x.close();}catch(Exception e){x.sendResponseHeaders(500,-1);}});
        server.setExecutor(Executors.newCachedThreadPool());server.start();System.out.println("SkillSwap running at http://localhost:8080");
    }
}
