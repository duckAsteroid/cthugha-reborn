package io.github.duckasteroid.cthugha.mcp;

import io.github.duckasteroid.cthugha.remote.TokenStore;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStatelessServerTransport;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * The MCP server, served at {@link #PATH} on the remote server's Jetty: the MCP Java SDK's
 * stateless Streamable HTTP servlet transport ({@code POST /mcp} answers each JSON-RPC request
 * with one JSON response; {@code GET /mcp} answers 405), behind the same bearer-token check as
 * the REST API.
 */
public final class McpEndpoint {

    public static final String PATH = "/mcp";

    private static final String INSTRUCTIONS = "Controls the Cthugha Reborn music visualiser. Call "
            + "describe first: it lists every parameter path with its type, range and description, and "
            + "templates for creating waves and animation packages. Change things with set_value, "
            + "run_action, set_animation and add_trigger; check the result with screenshot, audio_state "
            + "and events.";

    private final HttpServletStatelessServerTransport transport;
    private final McpStatelessSyncServer server;
    private final HttpServlet servlet;

    public McpEndpoint(McpTools tools, TokenStore tokenStore, ObjectMapper mapper, String version) {
        JacksonMcpJsonMapper json = new JacksonMcpJsonMapper(mapper);
        this.transport = HttpServletStatelessServerTransport.builder()
                .jsonMapper(json)
                .messageEndpoint(PATH)
                .build();
        this.server = McpServer.sync(transport)
                .serverInfo("cthugha-reborn", version)
                .instructions(INSTRUCTIONS)
                .jsonMapper(json)
                .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build())
                .tools(tools.specifications())
                .build();
        this.servlet = new AuthenticatingServlet(transport, tokenStore);
    }

    /** The servlet to mount at {@link #PATH}. */
    public HttpServlet servlet() {
        return servlet;
    }

    public void close() {
        server.close();
    }

    /** Rejects a request without a valid bearer token with 401, as the REST API does, before the transport sees it. */
    private static final class AuthenticatingServlet extends HttpServlet {
        private final HttpServlet delegate;
        private final TokenStore tokenStore;

        AuthenticatingServlet(HttpServlet delegate, TokenStore tokenStore) {
            this.delegate = delegate;
            this.tokenStore = tokenStore;
        }

        @Override
        public void init(ServletConfig config) throws ServletException {
            super.init(config);
            delegate.init(config);
        }

        @Override
        protected void service(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
            String auth = req.getHeader("Authorization");
            String token = (auth != null && auth.startsWith("Bearer ")) ? auth.substring(7) : null;
            if (!tokenStore.validate(token)) {
                resp.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                resp.setContentType("application/json");
                resp.getWriter().write("{\"error\":\"invalid_token\"}");
                return;
            }
            delegate.service(req, resp);
        }

        @Override
        public void destroy() {
            delegate.destroy();
            super.destroy();
        }
    }
}
