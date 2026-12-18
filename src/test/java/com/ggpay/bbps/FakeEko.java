package com.ggpay.bbps;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** A small Eko server for the tests. It answers with the formats seen on Eko's real test server. */
public final class FakeEko {

    public static final String PAY = "POST /customer/payment/bbps";
    public static final String FETCH = "GET /customer/payment/bbps/bill";
    public static final String INQUIRY = "GET /tools/reference/transaction";
    /** The connection drops after Eko received the request. */
    public static final String NO_ANSWER = "no answer";

    public static final Map<String, String> ANSWERS = new ConcurrentHashMap<>();
    public static final List<Call> CALLS = new CopyOnWriteArrayList<>();

    public record Call(String endpoint, String query, String body) {}

    private static final HttpServer SERVER = start();

    private FakeEko() {}

    public static String url() {
        return "http://localhost:" + SERVER.getAddress().getPort();
    }

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", FakeEko::answer);
            server.setExecutor(Executors.newCachedThreadPool(r -> {
                Thread t = new Thread(r);
                t.setDaemon(true);
                return t;
            }));
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void answer(HttpExchange http) throws IOException {
        String endpoint = http.getRequestMethod() + " " + http.getRequestURI().getPath();
        String query = http.getRequestURI().getRawQuery();
        String body = new String(http.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        CALLS.add(new Call(endpoint, query == null ? "" : URLDecoder.decode(query, StandardCharsets.UTF_8), body));
        String answer = ANSWERS.getOrDefault(endpoint, "{\"status\":1,\"message\":\"no stub for " + endpoint + "\"}");
        if (answer.equals(NO_ANSWER)) {
            http.close();
            return;
        }
        byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
        http.sendResponseHeaders(answer.startsWith("{") ? 200 : 504, bytes.length);
        http.getResponseBody().write(bytes);
        http.close();
    }

    /** Back to a normal day: one bill of 2870 that gets paid. */
    public static void reset() {
        CALLS.clear();
        ANSWERS.clear();
        ANSWERS.put("GET /customer/payment/bbps/categories", """
                {"status":0,"param_attributes":{"list_elements":[
                 {"operator_category_id":8,"operator_category_name":"Electricity","status":"1"},
                 {"operator_category_id":4,"operator_category_name":"DTH","status":"1"},
                 {"operator_category_id":5,"operator_category_name":"Mobile Prepaid","status":"1"}]}}""");
        ANSWERS.put("GET /customer/payment/bbps/operators", """
                {"status":0,"param_attributes":{"list_elements":[
                 {"operator_id":53,"name":"BEST Mumbai","billFetchResponse":0},
                 {"operator_id":190,"name":"UPPCL","billFetchResponse":0},
                 {"operator_id":5,"name":"No Bill Biller","billFetchResponse":0}]}}""");
        ANSWERS.put("GET /customer/payment/bbps/operator/53/parameters", """
                {"status":0,"param_attributes":{"fetchBill":1,"list_elements":[
                 {"param_name":"utility_acc_no","param_label":"Consumer Number","param_type":"Numeric",
                  "regex":"^[0-9]{10}$","error_message":"Please enter a valid 10 digit Consumer Number"}]}}""");
        ANSWERS.put("GET /customer/payment/bbps/operator/190/parameters", """
                {"status":0,"param_attributes":{"fetchBill":1,"list_elements":[
                 {"param_name":"utility_acc_no","param_label":"Consumer Number","param_type":"Numeric","regex":"^[0-9]{12}$"}]}}""");
        ANSWERS.put("GET /customer/payment/bbps/operators/190/district-discome", """
                {"status":0,"param_attributes":{"list_elements":[{"label":"Lucknow","value":"Lucknow-MVVNL"}]}}""");
        ANSWERS.put("GET /customer/payment/bbps/operator/5/parameters", """
                {"status":0,"param_attributes":{"fetchBill":0,"list_elements":[
                 {"param_name":"utility_acc_no","param_label":"Number","param_type":"Numeric","regex":"^[0-9]{10}$"},
                 {"param_name":"confirmation_mobile_no","param_label":"Mobile Number","param_type":"Numeric","regex":"^[0-9]{10}$"},
                 {"param_name":"Recharge Type","param_label":"Recharge Type","param_type":"List","regex":"1|3"},
                 {"param_name":"plan_name","param_label":"Distributor ID","param_type":"List","regex":"^[0-9]{8}$"}]}}""");
        billOf("2870.0");
        ANSWERS.put(PAY, """
                {"status":0,"response_type_id":333,"message":"Success","data":{"tx_status":"0","tid":"3570553488"}}""");
    }

    public static void billOf(String amount) {
        ANSWERS.put(FETCH, """
                {"response_status_id":-1,"status":0,"response_type_id":1052,"data":{"amount":"%s",
                 "utilitycustomername":"Amit Kumar","billDueDate":"20260728","billdate":"null"}}""".formatted(amount));
    }

    public static long calls(String endpoint) {
        return CALLS.stream().filter(c -> c.endpoint().equals(endpoint)).count();
    }
}
