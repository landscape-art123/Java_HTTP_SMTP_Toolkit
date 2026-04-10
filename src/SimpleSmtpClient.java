import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

public class SimpleSmtpClient {

    private Socket socket;
    private BufferedReader reader;
    private BufferedWriter writer;

   public static void main(String[] args) {
    try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
        System.out.println("      Java SMTP 邮件客户端实验");

        System.out.print("请输入 SMTP 服务器地址: ");
        String host = scanner.nextLine().trim();

        System.out.print("请输入端口号: ");
        int port = Integer.parseInt(scanner.nextLine().trim());

        System.out.println("请选择连接方式:");
        System.out.println("1. SSL");
        System.out.println("2. STARTTLS");
        System.out.println("3. 普通明文");
        System.out.print("请输入 1/2/3: ");
        String mode = scanner.nextLine().trim();

        boolean useSSL = "1".equals(mode);
        boolean useStartTLS = "2".equals(mode);

        System.out.print("请输入用户名（通常是邮箱账号）: ");
        String username = scanner.nextLine().trim();

        System.out.print("请输入密码或授权码: ");
        String password = scanner.nextLine().trim();

        System.out.print("请输入发件人邮箱: ");
        String from = scanner.nextLine().trim();

        System.out.print("请输入收件人邮箱（多个用英文逗号分隔）: ");
        String toInput = scanner.nextLine().trim();
        List<String> recipients = parseRecipients(toInput);

        System.out.print("请输入邮件主题: ");
        String subject = scanner.nextLine();

        System.out.println("请输入邮件正文，输入单独一行英文句点 . 结束:");
        StringBuilder bodyBuilder = new StringBuilder();
        while (true) {
            String line = scanner.nextLine();
            if (".".equals(line)) {
                break;
            }
            bodyBuilder.append(line).append("\r\n");
        }
        String body = bodyBuilder.toString();

        SimpleSmtpClient client = new SimpleSmtpClient();
        client.sendMail(host, port, useSSL, useStartTLS,
                username, password, from, recipients, subject, body);

        System.out.println("\n邮件发送完成。");

    } catch (Exception e) {
        System.out.println("\n发送失败: " + e.getMessage());
        e.printStackTrace();
    }
}

    public void sendMail(String host, int port, boolean useSSL, boolean useStartTLS,
                         String username, String password,
                         String from, List<String> recipients,
                         String subject, String body) throws Exception {

        connect(host, port, useSSL);

        // 1. 读取服务器欢迎信息
        String response = readResponse();
        checkResponse(response, "220");

        // 2. 发送 EHLO
        sendCommand("EHLO localhost");
        response = readResponse();
        checkResponseStartsWith(response, "250");

        // 3. 如果需要 STARTTLS，则升级连接
        if (useStartTLS) {
            sendCommand("STARTTLS");
            response = readResponse();
            checkResponse(response, "220");

            upgradeToTLS(host, port);

            sendCommand("EHLO localhost");
            response = readResponse();
            checkResponseStartsWith(response, "250");
        }

        // 4. 用户认证
        sendCommand("AUTH LOGIN");
        response = readResponse();
        checkResponse(response, "334");

        sendCommand(base64(username));
        response = readResponse();
        checkResponse(response, "334");

        sendCommand(base64(password));
        response = readResponse();
        checkResponse(response, "235");

        // 5. 发件人
        sendCommand("MAIL FROM:<" + from + ">");
        response = readResponse();
        checkResponseStartsWith(response, "250");

        // 6. 收件人
        for (String recipient : recipients) {
            sendCommand("RCPT TO:<" + recipient + ">");
            response = readResponse();
            checkResponseStartsWith(response, "250");
        }

        // 7. 开始传输数据
        sendCommand("DATA");
        response = readResponse();
        checkResponse(response, "354");

        // 8. 发送邮件头和正文
        String mailData = buildMailData(from, recipients, subject, body);
        sendRaw(mailData);
        sendRaw("\r\n.\r\n");

        response = readResponse();
        checkResponseStartsWith(response, "250");

        // 9. 退出
        sendCommand("QUIT");
        response = readResponse();
        checkResponseStartsWith(response, "221");

        close();
    }

    private void connect(String host, int port, boolean useSSL) throws Exception {
        if (useSSL) {
            SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
            socket = factory.createSocket(host, port);
            ((SSLSocket) socket).startHandshake();
        } else {
            socket = new Socket(host, port);
        }

        reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
    }

    private void upgradeToTLS(String host, int port) throws Exception {
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket sslSocket = (SSLSocket) factory.createSocket(socket, host, port, true);
        sslSocket.startHandshake();

        socket = sslSocket;
        reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
    }

    private void sendCommand(String command) throws IOException {
        System.out.println("C: " + command);
        writer.write(command + "\r\n");
        writer.flush();
    }

    private void sendRaw(String data) throws IOException {
        writer.write(data);
        writer.flush();
    }

    private String readResponse() throws IOException {
        StringBuilder sb = new StringBuilder();
        String line = reader.readLine();
        if (line == null) {
            throw new IOException("服务器断开连接");
        }

        sb.append(line).append("\n");
        System.out.println("S: " + line);

        // 处理多行响应，例如 250-xxx ... 最后一行是 250 xxx
        while (line.length() >= 4 && line.charAt(3) == '-') {
            line = reader.readLine();
            if (line == null) {
                break;
            }
            sb.append(line).append("\n");
            System.out.println("S: " + line);
        }

        return sb.toString().trim();
    }

    private void checkResponse(String response, String expectedCode) throws Exception {
        if (!response.startsWith(expectedCode)) {
            throw new Exception("服务器返回异常，期望 " + expectedCode + "，实际收到: " + response);
        }
    }

    private void checkResponseStartsWith(String response, String expectedCode) throws Exception {
        if (!response.startsWith(expectedCode)) {
            throw new Exception("服务器返回异常，期望以 " + expectedCode + " 开头，实际收到: " + response);
        }
    }

    private String buildMailData(String from, List<String> recipients, String subject, String body) {
        String encodedSubject = encodeMimeHeader(subject);
        String encodedBody = Base64.getMimeEncoder(76, "\r\n".getBytes(StandardCharsets.UTF_8))
                .encodeToString(body.getBytes(StandardCharsets.UTF_8));

        String date = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.ENGLISH)
                .format(new Date());

        StringBuilder sb = new StringBuilder();

        sb.append("From: <").append(from).append(">\r\n");
        sb.append("To: ").append(String.join(", ", recipients)).append("\r\n");
        sb.append("Subject: ").append(encodedSubject).append("\r\n");
        sb.append("Date: ").append(date).append("\r\n");
        sb.append("MIME-Version: 1.0\r\n");
        sb.append("Content-Type: text/plain; charset=UTF-8\r\n");
        sb.append("Content-Transfer-Encoding: base64\r\n");
        sb.append("\r\n");
        sb.append(encodedBody).append("\r\n");

        return sb.toString();
    }

    private String encodeMimeHeader(String text) {
        String encoded = Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
        return "=?UTF-8?B?" + encoded + "?=";
    }

    private String base64(String text) {
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private static List<String> parseRecipients(String input) {
        List<String> list = new ArrayList<>();
        String[] arr = input.split(",");
        for (String s : arr) {
            String email = s.trim();
            if (!email.isEmpty()) {
                list.add(email);
            }
        }
        return list;
    }

    private void close() {
        try {
            if (writer != null) writer.close();
        } catch (Exception ignored) {
        }
        try {
            if (reader != null) reader.close();
        } catch (Exception ignored) {
        }
        try {
            if (socket != null) socket.close();
        } catch (Exception ignored) {
        }
    }
}