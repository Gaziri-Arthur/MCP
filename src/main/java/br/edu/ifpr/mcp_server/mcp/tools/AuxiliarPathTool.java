package br.edu.ifpr.mcp_server.mcp.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import br.edu.ifpr.mcp_server.mcp.utils.McpToolDefinition;
import io.modelcontextprotocol.server.McpServer.SingleSessionSyncSpecification;
import io.modelcontextprotocol.server.McpServer.SyncSpecification;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.JsonSchema;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.Tool;

public class AuxiliarPathTool implements McpToolDefinition {

    // Defina o diretório raiz da SECAC absoluto aqui. 
    // Por ora, usa o diretório de execução do processo Java.
    private static final String ROOT_DIR = System.getProperty("user.dir"); //ALTERAÇÃO IMEDIATA
    private static final int MAX_RESULTS = 15;

    @Override
    public void register(SyncSpecification<SingleSessionSyncSpecification> mcp) throws Exception {
        JsonSchema inputSchema = new JsonSchema(
                "object",
                Map.of(
                    "termo_busca", Map.of(
                        "type", "string",
                        "description", "Parte do nome do arquivo, nome do aluno ou matrícula para realizar a busca no sistema."
                    ),
                    "subdiretorio", Map.of(
                        "type", "string", 
                        "description", "Pasta específica dentro do diretório raiz para restringir a busca. Se omitido, busca na raiz."
                    )
                ),
                List.of("termo_busca"), // O subdiretório é opcional
                false,
                null,
                null
        );

        Tool tool = Tool.builder()
                .name("buscar_arquivos")
                .title("Buscar Arquivos Locais")
                .description("Busca arquivos recursivamente a partir de um termo. Retorna o caminho específico, ou uma lista de caminhos absolutos correspondentes.")
                .inputSchema(inputSchema)
                .build();

        SyncToolSpecification toolSpec = SyncToolSpecification.builder()
                .tool(tool)
                .callHandler(this::run)
                .build();

        mcp.tools(toolSpec);
    }

    @Override
    public CallToolResult run(McpSyncServerExchange exchange, CallToolRequest request) {
        try {
            Map<String, Object> args = request.arguments();
            String termoBusca = (String) args.get("termo_busca");
            String subdiretorio = (String) args.get("subdiretorio");

            if (termoBusca == null || termoBusca.trim().isEmpty()) {
                return errorResult("Erro: O parâmetro 'termo_busca' é obrigatório e não pode estar vazio.");
            }

            Path searchRoot = Paths.get(ROOT_DIR);
            if (subdiretorio != null && !subdiretorio.trim().isEmpty()) {
                // Segurança: Impede sair da pasta raiz usando manipulação de string
                if (subdiretorio.contains("..")) {
                    return errorResult("Erro de segurança: Caminho de subdiretório inválido.");
                }
                searchRoot = searchRoot.resolve(subdiretorio);
            }

            if (!Files.exists(searchRoot) || !Files.isDirectory(searchRoot)) {
                return errorResult("Erro: O diretório de busca não existe ou é inválido: " + searchRoot.toAbsolutePath());
            }

            String termoLower = termoBusca.toLowerCase();
            List<String> resultados;

            // Busca recursiva utilizando NIO com fechamento automático (try-with-resources)
            try (Stream<Path> walk = Files.walk(searchRoot)) {
                resultados = walk
                        .filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().toLowerCase().contains(termoLower))
                        .limit(MAX_RESULTS + 1) // +1 para verificar se a busca excedeu o limite
                        .map(p -> p.toAbsolutePath().toString())
                        .collect(Collectors.toList());
            }

            StringBuilder output = new StringBuilder();
            if (resultados.isEmpty()) {
                output.append("Nenhum arquivo correspondente encontrado para o termo: '").append(termoBusca).append("'.");
            } else {
                boolean hasMore = resultados.size() > MAX_RESULTS;
                int displayCount = hasMore ? MAX_RESULTS : resultados.size();

                output.append("Encontrados ").append(hasMore ? "mais de " + MAX_RESULTS : resultados.size()).append(" arquivos.\n");
                
                if (hasMore) {
                    output.append("Exibindo os primeiros ").append(MAX_RESULTS).append(" resultados. Caso o arquivo correto não esteja na lista, refine o 'termo_busca' ou especifique um 'subdiretorio'.\n\n");
                } else {
                    output.append("\n");
                }

                for (int i = 0; i < displayCount; i++) {
                    output.append("- ").append(resultados.get(i)).append("\n");
                }
            }

            return CallToolResult.builder()
                .content(List.of(new TextContent(null, output.toString())))
                .isError(false)
                .build();

        } catch (IOException ex) {
            return errorResult("Erro de I/O ao ler o sistema de arquivos: " + ex.getMessage());
        } catch (Exception ex) {
            return errorResult("Erro interno na execução da ferramenta: " + ex.getMessage());
        }
    }

    private CallToolResult errorResult(String message) {
        return CallToolResult.builder()
            .content(List.of(new TextContent(null, message)))
            .isError(true)
            .build();
    }
}