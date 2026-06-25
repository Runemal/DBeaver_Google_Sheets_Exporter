package com.runemal.dbeaver.googlesheets;

import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.exec.DBCAttributeMetaData;
import org.jkiss.dbeaver.model.exec.DBCResultSet;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCStatement;
import org.jkiss.dbeaver.model.exec.DBCStatementType;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.tools.transfer.stream.IStreamDataExporterSite;
import org.jkiss.dbeaver.tools.transfer.stream.exporter.StreamExporterAbstract;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class GoogleSheetsExporter extends StreamExporterAbstract {
    private static final String PROP_SPREADSHEET_ID = "spreadsheetId";
    private static final String PROP_SHEET_NAME = "sheetName";
    private static final String PROP_ACCESS_TOKEN = "accessToken";
    private static final String PROP_SERVICE_ACCOUNT_FILE = "serviceAccountFile";
    private static final String PROP_CREATE_SPREADSHEET = "createSpreadsheet";
    private static final String PROP_NEW_SPREADSHEET_TITLE = "newSpreadsheetTitle";
    private static final String PROP_SHARE_WITH_EMAIL = "shareWithEmail";
    private static final String PROP_SHARE_ANYONE_WITH_LINK = "shareAnyoneWithLink";
    private static final String PROP_WRITE_MODE = "writeMode";
    private static final String PROP_CREATE_SHEET = "createSheet";
    private static final String PROP_READ_SQL_FROM_SHEET = "readSqlFromSheet";
    private static final String PROP_SQL_CELL = "sqlCell";
    private static final String PROP_SQL_SECURITY_CONFIRM = "sqlSecurityConfirm";
    private static final String PROP_VALUE_INPUT_OPTION = "valueInputOption";
    private static final String PROP_INCLUDE_HEADERS = "includeHeaders";
    private static final String PROP_FORMAT_VALUES = "formatValues";
    private static final String PROP_NULL_VALUE = "nullValue";
    private static final String PROP_BATCH_SIZE = "batchSize";

    private String spreadsheetId;
    private String sqlSourceSpreadsheetId;
    private String range;
    private String sheetName;
    private String accessToken;
    private String valueInputOption;
    private String createdSpreadsheetUrl;
    private String sharedWithEmail;
    private boolean createSpreadsheet;
    private boolean shareAnyoneWithLink;
    private boolean overwrite;
    private boolean createSheet;
    private boolean readSqlFromSheet;
    private String sqlCell;
    private boolean includeHeaders;
    private boolean formatValues;
    private String nullValue;
    private int batchSize;
    private long rowCount;
    private boolean cleared;
    private int writtenRows;
    private boolean initialized;
    private String initFailureMessage;
    private final List<List<Object>> pendingRows = new ArrayList<>();

    @Override
    public void init(IStreamDataExporterSite site) throws DBException {
        super.init(site);

        try {
            initProperties(site.getProperties());
            initialized = true;
        } catch (DBException e) {
            initFailureMessage = e.getMessage();
            throw e;
        } catch (RuntimeException e) {
            initFailureMessage = e.getMessage();
            throw e;
        }
    }

    private void initProperties(Map<String, Object> properties) throws DBException {
        accessToken = resolveAccessToken(properties);
        createSpreadsheet = getBoolean(properties, PROP_CREATE_SPREADSHEET, false);
        readSqlFromSheet = getBoolean(properties, PROP_READ_SQL_FROM_SHEET, false);
        String configuredSpreadsheetId = getString(properties, PROP_SPREADSHEET_ID, "");

        range = normalizeRange(getString(properties, PROP_SHEET_NAME, "Sheet1"));
        sheetName = extractSheetName(range);
        valueInputOption = getString(properties, PROP_VALUE_INPUT_OPTION, "RAW").toUpperCase(Locale.ROOT);
        overwrite = "overwrite".equalsIgnoreCase(getString(properties, PROP_WRITE_MODE, "append"));
        createSheet = getBoolean(properties, PROP_CREATE_SHEET, true);
        sqlCell = normalizeRange(getString(properties, PROP_SQL_CELL, "Query!A1"));
        includeHeaders = getBoolean(properties, PROP_INCLUDE_HEADERS, true);
        formatValues = getBoolean(properties, PROP_FORMAT_VALUES, false);
        nullValue = getString(properties, PROP_NULL_VALUE, "");
        batchSize = Math.max(1, getInteger(properties, PROP_BATCH_SIZE, 500));

        if (!"RAW".equals(valueInputOption) && !"USER_ENTERED".equals(valueInputOption)) {
            throw new DBException("Unsupported Google Sheets valueInputOption: " + valueInputOption);
        }

        if (readSqlFromSheet) {
            String confirmation = getString(properties, PROP_SQL_SECURITY_CONFIRM, "");
            if (!"I ACCEPT SQL RISK".equals(confirmation)) {
                throw new DBException("Reading SQL from Google Sheets requires exact confirmation: I ACCEPT SQL RISK. "
                    + "External SQL can read, modify, or delete data. Responsibility stays with the user.");
            }
            if (createSpreadsheet) {
                if (configuredSpreadsheetId.isEmpty()) {
                    throw new DBException("Set Spreadsheet ID to the SQL source spreadsheet when Create new spreadsheet and Read SQL from Google Sheets are both enabled");
                }
                sqlSourceSpreadsheetId = configuredSpreadsheetId;
            }
        }

        if (createSpreadsheet) {
            String title = getString(properties, PROP_NEW_SPREADSHEET_TITLE, "DBeaver export");
            try {
                createSpreadsheet(title.isEmpty() ? "DBeaver export" : title);
            } catch (IOException | DBException e) {
                throw new DBException("Cannot create Google spreadsheet. Check that Google Sheets API and Google Drive API are enabled, "
                    + "the token has spreadsheets/drive scopes, and the service account is allowed to create Drive files. "
                    + e.getMessage(), e);
            }
            try {
                shareCreatedSpreadsheet(properties);
            } catch (IOException | DBException e) {
                throw new DBException("Created Google spreadsheet "
                    + (createdSpreadsheetUrl == null ? spreadsheetId : createdSpreadsheetUrl)
                    + ", but cannot share it. Check Drive API permissions and the target email. "
                    + e.getMessage(), e);
            }
        } else {
            spreadsheetId = configuredSpreadsheetId.isEmpty() ? requireString(properties, PROP_SPREADSHEET_ID) : configuredSpreadsheetId;
        }

        if (readSqlFromSheet && sqlSourceSpreadsheetId == null) {
            sqlSourceSpreadsheetId = spreadsheetId;
        }
    }

    @Override
    public void exportHeader(DBCSession session) throws DBException, IOException {
        if (createSheet && sheetName != null && !sheetExists(sheetName)) {
            createSheet(sheetName);
        }

        if (overwrite && !cleared) {
            clearRange();
            cleared = true;
        }

        if (readSqlFromSheet) {
            exportSqlFromSheet(session);
            return;
        }

        if (includeHeaders) {
            List<Object> header = new ArrayList<>();
            for (DBDAttributeBinding attribute : getSite().getAttributes()) {
                header.add(attribute.getLabel());
            }
            addRow(header);
        }
    }

    @Override
    public void exportRow(DBCSession session, DBCResultSet resultSet, Object[] row) throws DBException, IOException {
        if (readSqlFromSheet) {
            return;
        }

        DBDAttributeBinding[] attributes = getSite().getAttributes();
        List<Object> values = new ArrayList<>(row.length);
        for (int i = 0; i < row.length; i++) {
            DBDAttributeBinding attribute = i < attributes.length ? attributes[i] : null;
            values.add(convertValue(attribute, row[i]));
        }
        addRow(values);
        rowCount++;
    }

    @Override
    public void exportFooter(DBRProgressMonitor monitor) throws DBException, IOException {
        if (!initialized) {
            if (getWriter() != null) {
                getWriter().printf("Google Sheets export did not start: %s%n",
                    initFailureMessage == null || initFailureMessage.isEmpty() ? "exporter was not initialized" : initFailureMessage);
                getWriter().flush();
            }
            return;
        }
        flushRows();
        if (getWriter() != null) {
            getWriter().printf("Exported %d data rows to Google Sheets spreadsheet %s, range %s.%n", rowCount, spreadsheetId, range);
            if (createdSpreadsheetUrl != null) {
                getWriter().printf("Created spreadsheet URL: %s%n", createdSpreadsheetUrl);
            }
            if (sharedWithEmail != null) {
                getWriter().printf("Shared editor access with: %s%n", sharedWithEmail);
            }
            if (shareAnyoneWithLink) {
                getWriter().printf("Anyone with link can edit: %s%n", createdSpreadsheetUrl == null ? spreadsheetId : createdSpreadsheetUrl);
            }
            getWriter().flush();
        }
    }

    private void exportSqlFromSheet(DBCSession exportSession) throws DBException, IOException {
        String sql = readSingleCell(sqlCell);
        if (sql.trim().isEmpty()) {
            throw new DBException("SQL source cell is empty: " + sqlCell);
        }

        try (DBCSession sqlSession = exportSession.getExecutionContext().openSession(
            exportSession.getProgressMonitor(),
            exportSession.getPurpose(),
            "Read SQL from Google Sheets"
        )) {
            try (DBCStatement statement = sqlSession.prepareStatement(DBCStatementType.QUERY, sql, false, false, false)) {
                boolean hasResultSet = statement.executeStatement();
                if (!hasResultSet) {
                    throw new DBException("SQL from Google Sheets did not return a result set. Update count: " + statement.getUpdateRowCount());
                }
                try (DBCResultSet sqlResultSet = statement.openResultSet()) {
                    List<? extends DBCAttributeMetaData> attributes = sqlResultSet.getMeta().getAttributes();
                    if (includeHeaders) {
                        List<Object> header = new ArrayList<>();
                        for (DBCAttributeMetaData attribute : attributes) {
                            String label = attribute.getLabel();
                            header.add(label == null || label.isEmpty() ? attribute.getName() : label);
                        }
                        addRow(header);
                    }
                    while (sqlResultSet.nextRow()) {
                        List<Object> sqlRow = new ArrayList<>(attributes.size());
                        for (int i = 0; i < attributes.size(); i++) {
                            sqlRow.add(convertSqlResultValue(sqlResultSet.getAttributeValue(i)));
                        }
                        addRow(sqlRow);
                        rowCount++;
                    }
                }
            }
        }
    }

    private Object convertSqlResultValue(Object value) {
        if (value == null) {
            return nullValue;
        }
        if (!formatValues && (value instanceof Number || value instanceof Boolean)) {
            return value;
        }
        return String.valueOf(value);
    }

    private Object convertValue(DBDAttributeBinding attribute, Object value) {
        if (value == null) {
            return nullValue;
        }
        if (!formatValues && (value instanceof Number || value instanceof Boolean)) {
            return value;
        }
        return attribute == null ? String.valueOf(value) : getValueDisplayString(attribute, value);
    }

    private void addRow(List<Object> values) throws DBException, IOException {
        pendingRows.add(values);
        if (pendingRows.size() >= batchSize) {
            flushRows();
        }
    }

    private void flushRows() throws DBException, IOException {
        if (pendingRows.isEmpty()) {
            return;
        }
        if (overwrite) {
            String endpoint = "https://sheets.googleapis.com/v4/spreadsheets/"
                + encodePath(spreadsheetId)
                + "/values/"
                + encodePath(updateRangeForNextBatch())
                + "?valueInputOption="
                + encodeQuery(valueInputOption);
            put(endpoint, toValuesJson(pendingRows));
            writtenRows += pendingRows.size();
        } else {
            String endpoint = "https://sheets.googleapis.com/v4/spreadsheets/"
                + encodePath(spreadsheetId)
                + "/values/"
                + encodePath(range)
                + ":append?valueInputOption="
                + encodeQuery(valueInputOption)
                + "&insertDataOption=INSERT_ROWS";
            post(endpoint, toValuesJson(pendingRows));
        }
        pendingRows.clear();
    }

    private void clearRange() throws DBException, IOException {
        String endpoint = "https://sheets.googleapis.com/v4/spreadsheets/"
            + encodePath(spreadsheetId)
            + "/values/"
            + encodePath(clearRangeForOverwrite())
            + ":clear";
        post(endpoint, "{}");
    }

    private String clearRangeForOverwrite() throws DBException, IOException {
        if (!isSingleCellRange(range)) {
            return range;
        }
        String topLeftRange = topLeftRange(range);
        int separator = topLeftRange.indexOf('!');
        if (separator < 0) {
            return topLeftRange;
        }

        CellReference startCell = parseCellReference(topLeftRange.substring(separator + 1));
        if (startCell == null || sheetName == null) {
            return topLeftRange;
        }

        SheetBounds bounds = getSheetBounds(sheetName);
        int endColumn = Math.max(startCell.column, bounds.columnCount);
        int endRow = Math.max(startCell.row, bounds.rowCount);
        return topLeftRange.substring(0, separator + 1)
            + startCell.toA1()
            + ":"
            + columnName(endColumn)
            + endRow;
    }

    private String updateRangeForNextBatch() {
        if (writtenRows == 0) {
            return topLeftRange(range);
        }
        return shiftTopLeftRow(range, writtenRows);
    }

    private void createSpreadsheet(String title) throws DBException, IOException {
        String body = "{\"properties\":{\"title\":" + quoteJson(title) + "}}";
        String response = postForResponse("https://sheets.googleapis.com/v4/spreadsheets", body);
        spreadsheetId = requireJsonString(response, "spreadsheetId");
        createdSpreadsheetUrl = getJsonString(response, "spreadsheetUrl", "https://docs.google.com/spreadsheets/d/" + spreadsheetId + "/edit");
    }

    private void shareCreatedSpreadsheet(Map<String, Object> properties) throws DBException, IOException {
        String email = getString(properties, PROP_SHARE_WITH_EMAIL, "");
        if (!email.isEmpty()) {
            createDrivePermission("{\"type\":\"user\",\"role\":\"writer\",\"emailAddress\":" + quoteJson(email) + "}", true);
            sharedWithEmail = email;
        }
        if (getBoolean(properties, PROP_SHARE_ANYONE_WITH_LINK, false)) {
            createDrivePermission("{\"type\":\"anyone\",\"role\":\"writer\"}", false);
            shareAnyoneWithLink = true;
        }
    }

    private void createDrivePermission(String permissionJson, boolean sendNotificationEmail) throws DBException, IOException {
        String endpoint = "https://www.googleapis.com/drive/v3/files/"
            + encodePath(spreadsheetId)
            + "/permissions?sendNotificationEmail="
            + sendNotificationEmail;
        postForResponse(endpoint, permissionJson);
    }

    private boolean sheetExists(String title) throws DBException, IOException {
        String endpoint = "https://sheets.googleapis.com/v4/spreadsheets/"
            + encodePath(spreadsheetId)
            + "?fields=sheets.properties.title";
        String response = get(endpoint);
        return response.contains("\"title\":\"" + escapeJsonForSearch(title) + "\"")
            || response.contains("\"title\": \"" + escapeJsonForSearch(title) + "\"");
    }

    private SheetBounds getSheetBounds(String title) throws DBException, IOException {
        String endpoint = "https://sheets.googleapis.com/v4/spreadsheets/"
            + encodePath(spreadsheetId)
            + "?fields=sheets.properties(title,gridProperties(rowCount,columnCount))";
        String response = get(endpoint);
        int searchFrom = 0;
        while (true) {
            int titleKey = response.indexOf("\"title\"", searchFrom);
            if (titleKey < 0) {
                break;
            }
            String foundTitle = getJsonStringAtKey(response, titleKey, "");
            if (title.equals(foundTitle)) {
                int gridProperties = response.indexOf("\"gridProperties\"", titleKey);
                if (gridProperties < 0) {
                    break;
                }
                int rowCount = getJsonInteger(response, "rowCount", gridProperties, 1000);
                int columnCount = getJsonInteger(response, "columnCount", gridProperties, 26);
                return new SheetBounds(rowCount, columnCount);
            }
            searchFrom = titleKey + 7;
        }
        return new SheetBounds(1000, 26);
    }

    private void createSheet(String title) throws DBException, IOException {
        String endpoint = "https://sheets.googleapis.com/v4/spreadsheets/"
            + encodePath(spreadsheetId)
            + ":batchUpdate";
        String body = "{\"requests\":[{\"addSheet\":{\"properties\":{\"title\":" + quoteJson(title) + "}}}]}";
        post(endpoint, body);
    }

    private String readSingleCell(String a1Range) throws DBException, IOException {
        String endpoint = "https://sheets.googleapis.com/v4/spreadsheets/"
            + encodePath(sqlSourceSpreadsheetId == null ? spreadsheetId : sqlSourceSpreadsheetId)
            + "/values/"
            + encodePath(a1Range)
            + "?majorDimension=ROWS";
        String response = get(endpoint);
        String values = getJsonArrayBody(response, "values");
        if (values.isEmpty()) {
            return "";
        }
        int firstQuote = values.indexOf('"');
        if (firstQuote < 0) {
            return "";
        }
        return parseJsonStringAt(values, firstQuote);
    }

    private String get(String endpoint) throws DBException, IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(endpoint).toURL().openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(30000);
        connection.setReadTimeout(120000);
        connection.setRequestProperty("Authorization", "Bearer " + accessToken);

        int status = connection.getResponseCode();
        String responseBody = readResponseBody(connection);
        if (status < 200 || status >= 300) {
            String message = connection.getResponseMessage();
            throw new DBException("Google Sheets API returned HTTP " + status
                + (message == null ? "" : ": " + message)
                + (responseBody.isEmpty() ? "" : ". Response: " + responseBody));
        }
        return responseBody;
    }

    private void post(String endpoint, String body) throws DBException, IOException {
        postForResponse(endpoint, body);
    }

    private void put(String endpoint, String body) throws DBException, IOException {
        requestWithBody("PUT", endpoint, body);
    }

    private String postForResponse(String endpoint, String body) throws DBException, IOException {
        return requestWithBody("POST", endpoint, body);
    }

    private String requestWithBody(String method, String endpoint, String body) throws DBException, IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(endpoint).toURL().openConnection();
        connection.setRequestMethod(method);
        connection.setDoOutput(true);
        connection.setConnectTimeout(30000);
        connection.setReadTimeout(120000);
        connection.setRequestProperty("Authorization", "Bearer " + accessToken);
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");

        byte[] payload = body.getBytes(StandardCharsets.UTF_8);
        connection.setRequestProperty("Content-Length", Integer.toString(payload.length));
        try (OutputStream output = connection.getOutputStream()) {
            output.write(payload);
        }

        int status = connection.getResponseCode();
        String responseBody = readResponseBody(connection);
        if (status < 200 || status >= 300) {
            String message = connection.getResponseMessage();
            throw new DBException("Google Sheets API returned HTTP " + status
                + (message == null ? "" : ": " + message)
                + (responseBody.isEmpty() ? "" : ". Response: " + responseBody));
        }
        return responseBody;
    }

    private static String resolveAccessToken(Map<String, Object> properties) throws DBException {
        String explicitToken = getString(properties, PROP_ACCESS_TOKEN, "");
        if (!explicitToken.isEmpty()) {
            if (explicitToken.startsWith("{")) {
                return createServiceAccountAccessToken(explicitToken);
            }
            return explicitToken;
        }

        String serviceAccountFile = getString(properties, PROP_SERVICE_ACCOUNT_FILE, "");
        if (!serviceAccountFile.isEmpty()) {
            try {
                String json = Files.readString(Path.of(serviceAccountFile), StandardCharsets.UTF_8);
                return createServiceAccountAccessToken(json);
            } catch (IOException e) {
                throw new DBException("Cannot read service account JSON file: " + serviceAccountFile, e);
            }
        }

        throw new DBException("Set either OAuth access token or Service account JSON file");
    }

    private static String createServiceAccountAccessToken(String serviceAccountJson) throws DBException {
        String clientEmail = requireJsonString(serviceAccountJson, "client_email");
        String privateKey = requireJsonString(serviceAccountJson, "private_key");
        String tokenUri = getJsonString(serviceAccountJson, "token_uri", "https://oauth2.googleapis.com/token");
        long now = System.currentTimeMillis() / 1000L;

        String headerJson = "{\"alg\":\"RS256\",\"typ\":\"JWT\"}";
        String claimsJson = "{"
            + "\"iss\":" + quoteJson(clientEmail) + ","
            + "\"scope\":\"https://www.googleapis.com/auth/spreadsheets https://www.googleapis.com/auth/drive\","
            + "\"aud\":" + quoteJson(tokenUri) + ","
            + "\"iat\":" + now + ","
            + "\"exp\":" + (now + 3600)
            + "}";

        String signingInput = base64Url(headerJson.getBytes(StandardCharsets.UTF_8))
            + "."
            + base64Url(claimsJson.getBytes(StandardCharsets.UTF_8));
        String assertion;
        try {
            assertion = signingInput + "." + base64Url(sign(signingInput, privateKey));
        } catch (GeneralSecurityException e) {
            throw new DBException("Cannot sign Google service account JWT", e);
        }

        String body = "grant_type=" + encodeQuery("urn:ietf:params:oauth:grant-type:jwt-bearer")
            + "&assertion=" + encodeQuery(assertion);
        try {
            String response = postForm(tokenUri, body);
            return requireJsonString(response, "access_token");
        } catch (IOException e) {
            throw new DBException("Cannot obtain Google service account access token", e);
        }
    }

    private static byte[] sign(String signingInput, String privateKeyPem) throws GeneralSecurityException {
        String base64Key = privateKeyPem
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replaceAll("\\s+", "");
        byte[] keyBytes = Base64.getDecoder().decode(base64Key);
        PrivateKey privateKey = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(privateKey);
        signature.update(signingInput.getBytes(StandardCharsets.UTF_8));
        return signature.sign();
    }

    private static String postForm(String endpoint, String body) throws IOException, DBException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(endpoint).toURL().openConnection();
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setConnectTimeout(30000);
        connection.setReadTimeout(120000);
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8");

        byte[] payload = body.getBytes(StandardCharsets.UTF_8);
        connection.setRequestProperty("Content-Length", Integer.toString(payload.length));
        try (OutputStream output = connection.getOutputStream()) {
            output.write(payload);
        }

        int status = connection.getResponseCode();
        String responseBody = readResponseBody(connection);
        if (status < 200 || status >= 300) {
            throw new DBException("Google token endpoint returned HTTP " + status
                + (responseBody.isEmpty() ? "" : ". Response: " + responseBody));
        }
        return responseBody;
    }

    private static String readResponseBody(HttpURLConnection connection) throws IOException {
        InputStream stream = connection.getErrorStream();
        if (stream == null) {
            stream = connection.getInputStream();
        }
        if (stream == null) {
            return "";
        }
        try (InputStream input = stream) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String toValuesJson(List<List<Object>> rows) {
        StringBuilder json = new StringBuilder();
        json.append("{\"majorDimension\":\"ROWS\",\"values\":[");
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            if (rowIndex > 0) {
                json.append(',');
            }
            json.append('[');
            List<Object> row = rows.get(rowIndex);
            for (int colIndex = 0; colIndex < row.size(); colIndex++) {
                if (colIndex > 0) {
                    json.append(',');
                }
                appendJsonValue(json, row.get(colIndex));
            }
            json.append(']');
        }
        json.append("]}");
        return json.toString();
    }

    private static void appendJsonValue(StringBuilder json, Object value) {
        if (value instanceof Number || value instanceof Boolean) {
            json.append(value);
            return;
        }
        json.append('"');
        String string = value == null ? "" : String.valueOf(value);
        for (int i = 0; i < string.length(); i++) {
            char c = string.charAt(i);
            switch (c) {
                case '"':
                    json.append("\\\"");
                    break;
                case '\\':
                    json.append("\\\\");
                    break;
                case '\b':
                    json.append("\\b");
                    break;
                case '\f':
                    json.append("\\f");
                    break;
                case '\n':
                    json.append("\\n");
                    break;
                case '\r':
                    json.append("\\r");
                    break;
                case '\t':
                    json.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        json.append(String.format("\\u%04x", (int) c));
                    } else {
                        json.append(c);
                    }
                    break;
            }
        }
        json.append('"');
    }

    private static String normalizeRange(String sheetNameOrRange) {
        String value = sheetNameOrRange == null || sheetNameOrRange.trim().isEmpty() ? "Sheet1" : sheetNameOrRange.trim();
        if (value.contains("!")) {
            return value;
        }
        if (value.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            return value + "!A1";
        }
        String escaped = value.replace("'", "''");
        return "'" + escaped + "'!A1";
    }

    private static boolean isSingleCellRange(String range) {
        int separator = range.indexOf('!');
        String cellRange = separator >= 0 ? range.substring(separator + 1) : range;
        return cellRange.matches("\\$?[A-Za-z]+\\$?\\d+");
    }

    private static String topLeftRange(String range) {
        int separator = range.indexOf('!');
        if (separator < 0) {
            return range;
        }
        String sheetPart = range.substring(0, separator);
        String cellRange = range.substring(separator + 1);
        int colon = cellRange.indexOf(':');
        String topLeft = colon >= 0 ? cellRange.substring(0, colon) : cellRange;
        return sheetPart + "!" + topLeft;
    }

    private static String shiftTopLeftRow(String range, int rowOffset) {
        String topLeftRange = topLeftRange(range);
        int separator = topLeftRange.indexOf('!');
        String sheetPart = separator >= 0 ? topLeftRange.substring(0, separator + 1) : "";
        String cell = separator >= 0 ? topLeftRange.substring(separator + 1) : topLeftRange;

        int digitStart = -1;
        for (int i = 0; i < cell.length(); i++) {
            if (Character.isDigit(cell.charAt(i))) {
                digitStart = i;
                break;
            }
        }
        if (digitStart < 0) {
            return topLeftRange;
        }

        String column = cell.substring(0, digitStart);
        String rowText = cell.substring(digitStart).replace("$", "");
        try {
            int row = Integer.parseInt(rowText);
            return sheetPart + column + (row + rowOffset);
        } catch (NumberFormatException e) {
            return topLeftRange;
        }
    }

    private static CellReference parseCellReference(String cell) {
        int digitStart = -1;
        for (int i = 0; i < cell.length(); i++) {
            if (Character.isDigit(cell.charAt(i))) {
                digitStart = i;
                break;
            }
        }
        if (digitStart <= 0) {
            return null;
        }

        String columnText = cell.substring(0, digitStart).replace("$", "");
        String rowText = cell.substring(digitStart).replace("$", "");
        if (columnText.isEmpty() || rowText.isEmpty()) {
            return null;
        }

        try {
            int row = Integer.parseInt(rowText);
            int column = columnNumber(columnText);
            if (row < 1 || column < 1) {
                return null;
            }
            return new CellReference(column, row);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int columnNumber(String columnName) {
        int result = 0;
        for (int i = 0; i < columnName.length(); i++) {
            char c = Character.toUpperCase(columnName.charAt(i));
            if (c < 'A' || c > 'Z') {
                return -1;
            }
            result = result * 26 + (c - 'A' + 1);
        }
        return result;
    }

    private static String columnName(int columnNumber) {
        StringBuilder name = new StringBuilder();
        int current = columnNumber;
        while (current > 0) {
            current--;
            name.insert(0, (char) ('A' + (current % 26)));
            current /= 26;
        }
        return name.length() == 0 ? "A" : name.toString();
    }

    private static String extractSheetName(String range) {
        int separator = range.indexOf('!');
        if (separator <= 0) {
            return null;
        }
        String title = range.substring(0, separator);
        if (title.length() >= 2 && title.charAt(0) == '\'' && title.charAt(title.length() - 1) == '\'') {
            return title.substring(1, title.length() - 1).replace("''", "'");
        }
        return title;
    }

    private static String requireString(Map<String, Object> properties, String key) throws DBException {
        String value = getString(properties, key, "");
        if (value.isEmpty()) {
            throw new DBException("Missing required Google Sheets export property: " + key);
        }
        return value;
    }

    private static String requireJsonString(String json, String key) throws DBException {
        String value = getJsonString(json, key, "");
        if (value.isEmpty()) {
            throw new DBException("Missing required JSON field: " + key);
        }
        return value;
    }

    private static String getJsonString(String json, String key, String defaultValue) throws DBException {
        String pattern = "\"" + key + "\"";
        int keyStart = json.indexOf(pattern);
        if (keyStart < 0) {
            return defaultValue;
        }
        return getJsonStringAtKey(json, keyStart, defaultValue);
    }

    private static String getJsonStringAtKey(String json, int keyStart, String defaultValue) throws DBException {
        String keyEndMarker = "\"";
        int keyEnd = json.indexOf(keyEndMarker, keyStart + 1);
        if (keyEnd < 0) {
            return defaultValue;
        }
        int colon = json.indexOf(':', keyEnd + 1);
        if (colon < 0) {
            return defaultValue;
        }
        int startQuote = json.indexOf('"', colon + 1);
        if (startQuote < 0) {
            return defaultValue;
        }

        return parseJsonStringAt(json, startQuote);
    }

    private static int getJsonInteger(String json, String key, int fromIndex, int defaultValue) {
        String pattern = "\"" + key + "\"";
        int keyStart = json.indexOf(pattern, fromIndex);
        if (keyStart < 0) {
            return defaultValue;
        }
        int colon = json.indexOf(':', keyStart + pattern.length());
        if (colon < 0) {
            return defaultValue;
        }
        int valueStart = colon + 1;
        while (valueStart < json.length() && Character.isWhitespace(json.charAt(valueStart))) {
            valueStart++;
        }
        int valueEnd = valueStart;
        while (valueEnd < json.length() && Character.isDigit(json.charAt(valueEnd))) {
            valueEnd++;
        }
        if (valueEnd == valueStart) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(json.substring(valueStart, valueEnd));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private static String parseJsonStringAt(String json, int startQuote) throws DBException {
        StringBuilder value = new StringBuilder();
        boolean escaped = false;
        for (int i = startQuote + 1; i < json.length(); i++) {
            char c = json.charAt(i);
            if (escaped) {
                switch (c) {
                    case '"':
                    case '\\':
                    case '/':
                        value.append(c);
                        break;
                    case 'b':
                        value.append('\b');
                        break;
                    case 'f':
                        value.append('\f');
                        break;
                    case 'n':
                        value.append('\n');
                        break;
                    case 'r':
                        value.append('\r');
                        break;
                    case 't':
                        value.append('\t');
                        break;
                    case 'u':
                        if (i + 4 >= json.length()) {
                            throw new DBException("Invalid unicode escape in JSON string");
                        }
                        value.append((char) Integer.parseInt(json.substring(i + 1, i + 5), 16));
                        i += 4;
                        break;
                    default:
                        value.append(c);
                        break;
                }
                escaped = false;
            } else if (c == '\\') {
                escaped = true;
            } else if (c == '"') {
                return value.toString();
            } else {
                value.append(c);
            }
        }
        throw new DBException("Unterminated JSON string");
    }

    private static String getJsonArrayBody(String json, String key) {
        String pattern = "\"" + key + "\"";
        int keyStart = json.indexOf(pattern);
        if (keyStart < 0) {
            return "";
        }
        int colon = json.indexOf(':', keyStart + pattern.length());
        if (colon < 0) {
            return "";
        }
        int arrayStart = json.indexOf('[', colon + 1);
        if (arrayStart < 0) {
            return "";
        }

        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = arrayStart; i < json.length(); i++) {
            char c = json.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
                if (depth == 0) {
                    return json.substring(arrayStart, i + 1);
                }
            }
        }
        return "";
    }

    private static String quoteJson(String value) {
        StringBuilder json = new StringBuilder();
        appendJsonValue(json, value);
        return json.toString();
    }

    private static String escapeJsonForSearch(String value) {
        String quoted = quoteJson(value);
        return quoted.substring(1, quoted.length() - 1);
    }

    private static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String getString(Map<String, Object> properties, String key, String defaultValue) {
        Object value = properties.get(key);
        return value == null ? defaultValue : String.valueOf(value).trim();
    }

    private static boolean getBoolean(Map<String, Object> properties, String key, boolean defaultValue) {
        Object value = properties.get(key);
        return value == null ? defaultValue : Boolean.parseBoolean(String.valueOf(value));
    }

    private static int getInteger(Map<String, Object> properties, String key, int defaultValue) {
        Object value = properties.get(key);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private static String encodePath(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String encodeQuery(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static final class CellReference {
        private final int column;
        private final int row;

        private CellReference(int column, int row) {
            this.column = column;
            this.row = row;
        }

        private String toA1() {
            return columnName(column) + row;
        }
    }

    private static final class SheetBounds {
        private final int rowCount;
        private final int columnCount;

        private SheetBounds(int rowCount, int columnCount) {
            this.rowCount = rowCount;
            this.columnCount = columnCount;
        }
    }
}
