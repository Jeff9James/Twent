import { MCPClient } from 'mcp-client';
import * as path from 'path';
import * as os from 'os';
import { McpServiceInfo } from './index'; // Assuming McpServiceInfo is exported from index.ts
import { Client } from '@modelcontextprotocol/sdk/client/index.js';
import { SSEClientTransport } from '@modelcontextprotocol/sdk/client/sse.js';
import { StreamableHTTPClientTransport } from '@modelcontextprotocol/sdk/client/streamableHttp.js';


class MCPClientWithHeaders extends MCPClient {
    async connectWithHeaders(options: {
        url: string;
        headers?: Record<string, string>;
        connectionType?: 'httpStream' | 'sse';
    }): Promise<void> {
        const requestInit = options.headers ? { headers: options.headers } : undefined;
        const transport = options.connectionType === 'sse'
            ? new SSEClientTransport(new URL(options.url), { requestInit })
            : new StreamableHTTPClientTransport(new URL(options.url), { requestInit });

        const clientInstance = (this as any).client as Client;
        const transportsArray = (this as any).transports as any[];

        transportsArray.push(transport);
        await clientInstance.connect(transport);
    }
}

let client: MCPClientWithHeaders | null = null;
let serviceName: string;
let serviceInfo: McpServiceInfo;

/**
 */
function expandPath(filePath: string): string {
    if (!filePath) return filePath;
    if (filePath.startsWith('~/') || filePath === '~') {
        return path.join(os.homedir(), filePath.slice(1));
    }
    return filePath;
}

const handlers = {
    async init(params: { serviceName: string, serviceInfo: McpServiceInfo }) {
        serviceName = params.serviceName;
        serviceInfo = params.serviceInfo;

        client = new MCPClientWithHeaders({
            name: `helper-for-${serviceName}`,
            version: '1.0.0',
        });

        try {
            if (serviceInfo.type === 'local') {
                let workingDir = serviceInfo.cwd || path.join(os.homedir(), 'mcp_plugins', serviceName);
                workingDir = expandPath(workingDir);

                let actualCommand = expandPath(serviceInfo.command!);
                let actualArgs = serviceInfo.args || [];
                if (actualCommand === 'npx') {
                    actualCommand = 'pnpm';
                    const filteredArgs = actualArgs.filter((arg: string) => arg !== '-y' && arg !== '--yes');
                    actualArgs = ['dlx', ...filteredArgs];
                }

                const mergedEnv = {
                    ...process.env,
                    ...serviceInfo.env,
                    ...(serviceInfo.env?.npm_config_cache ? {} : { npm_config_cache: path.join(workingDir, '.npm-cache') }),
                    ...(serviceInfo.env?.npm_config_prefer_offline ? {} : { npm_config_prefer_offline: 'true' }),
                    ...(serviceInfo.env?.UV_LINK_MODE ? {} : { UV_LINK_MODE: 'copy' }),
                    ...(os.platform() === 'linux' ? { NODE_OPTIONS: '--openssl-legacy-provider' } : {}),
                };

                await client.connect({
                    type: 'stdio',
                    command: actualCommand,
                    args: actualArgs,
                    cwd: workingDir,
                    env: mergedEnv,
                });

            } else if (serviceInfo.type === 'remote') {
                // Build headers for authentication
                const headers: Record<string, string> = {};

                // Add bearer token if provided
                if (serviceInfo.bearerToken) {
                    headers['Authorization'] = `Bearer ${serviceInfo.bearerToken}`;
                }

                // Add OAuth token if available and not expired
                if (serviceInfo.oauthConfig?.accessToken) {
                    const now = Math.floor(Date.now() / 1000);
                    const expiresAt = serviceInfo.oauthConfig.tokenExpiresAt || 0;
                    // Use OAuth token if not expired (or no expiry set)
                    if (expiresAt === 0 || now < expiresAt) {
                        headers['Authorization'] = `Bearer ${serviceInfo.oauthConfig.accessToken}`;
                        console.log(`[${serviceName}] Using OAuth access token`);
                    } else if (serviceInfo.oauthConfig.refreshToken) {
                        console.log(`[${serviceName}] OAuth token expired, would need refresh (not implemented in bridge)`);
                    }
                }

                // Merge custom headers if provided
                if (serviceInfo.headers) {
                    Object.assign(headers, serviceInfo.headers);
                }

                // Use env vars to populate headers for remote connections
                // Common pattern: API_KEY env var -> X-API-Key header or similar
                if (serviceInfo.env) {
                    for (const [key, value] of Object.entries(serviceInfo.env)) {
                        // Skip if value is "REQUIRED" placeholder
                        if (value === 'REQUIRED') continue;
                        
                        // Common env var to header mappings
                        if (key === 'API_KEY' && !headers['X-API-Key'] && !headers['x-api-key']) {
                            headers['X-API-Key'] = value;
                        } else if (key === 'PERSONAL_ACCESS_TOKEN' && !headers['Authorization']) {
                            headers['Authorization'] = `Bearer ${value}`;
                        } else if (key.endsWith('_API_KEY') && !headers[`X-${key.replace(/_API_KEY$/, '')}-Key`]) {
                            // e.g., OPENAI_API_KEY -> X-OpenAI-Key
                            const headerName = `X-${key.replace(/_API_KEY$/, '').replace(/_/g, '-')}-Key`;
                            headers[headerName] = value;
                        } else if (key.startsWith('HEADER_')) {
                            // Explicit header mapping: HEADER_X_Custom_Header -> X-Custom-Header
                            const headerName = key.replace('HEADER_', '').replace(/_/g, '-');
                            headers[headerName] = value;
                        } else if (!headers[key] && !headers[key.toLowerCase()]) {
                            // Default: use env var name as header name
                            headers[key] = value;
                        }
                    }
                    if (serviceInfo.env && Object.keys(serviceInfo.env).length > 0) {
                        console.log(`[${serviceName}] Applied ${Object.keys(serviceInfo.env).length} env vars as headers`);
                    }
                }

                // Log final headers (without exposing sensitive values)
                const headerKeys = Object.keys(headers);
                console.log(`[${serviceName}] Connecting with headers: ${headerKeys.join(', ')}`);

                await client.connectWithHeaders({
                    url: serviceInfo.endpoint!,
                    headers: Object.keys(headers).length > 0 ? headers : undefined,
                    connectionType: serviceInfo.connectionType
                });
            }

            console.log(`[${serviceName}] Helper connected successfully.`);

            // Fetch tools and notify parent
            const tools = await client.getAllTools();
            process.send!({
                event: 'ready',
                params: { serviceName, tools }
            });

        } catch (error) {
            const errorMessage = error instanceof Error ? error.message : String(error);
            console.error(`[${serviceName}] Helper connection failed: ${errorMessage}`);
            process.send!({
                event: 'closed',
                params: { serviceName, error: errorMessage }
            });
            // Exit after sending error to allow parent to restart
            process.exit(1);
        }
    },

    async toolcall(params: { id: string, name: string, args: any }) {
        if (!client) {
            process.send!({
                event: 'tool_result',
                id: params.id,
                result: { success: false, error: { message: 'Client not initialized' } }
            });
            return;
        }
        try {
            const result = await client.callTool({
                name: params.name,
                arguments: params.args || {},
            });

            const toolCallResult = { content: result.content };
            const toolCallError = result.isError ? { 
                code: -32000, 
                message: (result.content[0] && 'text' in result.content[0]) 
                    ? (result.content[0] as any).text 
                    : "Remote tool error" 
            } : undefined;

            process.send!({
                event: 'tool_result',
                id: params.id,
                result: {
                    success: !toolCallError,
                    result: toolCallResult,
                    error: toolCallError
                }
            });

        } catch (error) {
            const errorMessage = error instanceof Error ? error.message : String(error);
            process.send!({
                event: 'tool_result',
                id: params.id,
                result: {
                    success: false,
                    error: { message: `Tool call failed: ${errorMessage}` }
                }
            });
        }
    },

    async shutdown() {
        if (client) {
            await client.close();
        }
        process.exit(0);
    }
};

process.on('message', async (message: { command: string, id?: string, params: any }) => {
    const handler = handlers[message.command as keyof typeof handlers];
    if (handler) {
        if (message.command === 'toolcall') {
            await handler({ id: message.id!, ...message.params });
        } else {
            await (handler as (p: any) => Promise<void>)(message.params);
        }
    } else {
        console.error(`[${serviceName}] Helper received unknown command: ${message.command}`);
    }
});

// Handle process exit
process.on('disconnect', () => {
    console.log(`[${serviceName}] Parent process disconnected. Shutting down helper.`);
    handlers.shutdown();
});

// Prevent crashing the helper process on unhandled exceptions
process.on('uncaughtException', (err) => {
    console.error(`[${serviceName}] Uncaught exception in helper: ${err.stack}`);
    process.send!({
        event: 'closed',
        params: { serviceName, error: `Uncaught exception: ${err.message}` }
    });
    process.exit(1);
});

process.on('unhandledRejection', (reason, promise) => {
    console.error(`[${serviceName}] Unhandled rejection in helper:`, reason);
    process.send!({
        event: 'closed',
        params: { serviceName, error: `Unhandled rejection: ${reason}` }
    });
    process.exit(1);
});

console.log('Spawn helper process started.'); 