package br.edu.ifpr.mcp_server.mcp.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    private static final String ROOT_DIR = System.getProperty("D:\\Testes_MCP"); // ALTERAÇÃO IMEDIATA
    private static final int MAX_RESULTS = 15;

    @Override
    public void register(SyncSpecification<SingleSessionSyncSpecification> mcp) throws Exception {
        JsonSchema inputSchema = new JsonSchema(
                "object",
                Map.of(
                        "termo_busca", Map.of(
                                "type", "string",
                                "description",
                                "Obrigatório. Parte do nome do arquivo, nome do aluno ou matrícula para realizar a busca no sistema."),
                        "subdiretorio", Map.of(
                                "type", "string",
                                "description",
                                "Opcional. Fragmento do nome da pasta para restringir a busca. Se omitido, busca a partir da raiz.")),
                List.of("termo_busca"), // Termo busca obrigatório
                false,
                null,
                null);

        Tool tool = Tool.builder()
                .name("buscar_caminhos_arquivos")
                .title("Buscar Caminhos de Arquivos Locais")
                .description(
                        "Busca arquivos recursivamente a partir de um termo. Retorna o caminho específico, ou uma lista de caminhos absolutos correspondentes.")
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
                return errorResult("Erro: O parâmetro 'termo_busca' é obrigatório.");
            }

            Path rootPath = Paths.get(ROOT_DIR);
            if (!Files.exists(rootPath) || !Files.isDirectory(rootPath)) {
                return errorResult("Erro interno: O diretório raiz configurado no servidor é inválido: " + rootPath.toAbsolutePath());
            }

            String termoLower = termoBusca.toLowerCase();
            String subLower = (subdiretorio != null && !subdiretorio.trim().isEmpty()) ? subdiretorio.toLowerCase() : null;

            if (subLower != null && subLower.contains("..")) { // path traversal prevention
                return errorResult("Erro de segurança: O uso de '..' não é permitido nos parâmetros de busca.");
            }

            List<Path> diretoriosAlvo = new ArrayList<>();

            if (subLower != null) {
                try (Stream<Path> dirWalk = Files.walk(rootPath)) {
                    diretoriosAlvo = dirWalk
                            .filter(Files::isDirectory)
                            .filter(p -> p.getFileName() != null && p.getFileName().toString().toLowerCase().contains(termoLower))
                            .collect(Collectors.toList());
                }

                if (diretoriosAlvo.isEmpty()) {
                    return CallToolResult.builder()
                        .content(List.of(new TextContent(null, "Nenhum diretório encontrado correspondente ao fragmento: '" + subdiretorio + "'.")))
                        .isError(false)
                        .build();
                }
            } else {
                diretoriosAlvo.add(rootPath);
            }

            Set<String> resultadosUnicos = new LinkedHashSet<>();

            // unique files identification in the found directories
            for (Path dir : diretoriosAlvo) {
                if (resultadosUnicos.size() >= MAX_RESULTS + 1) break; 

                try (Stream<Path> fileWalk = Files.walk(dir)) {
                    List<String> parciais = fileWalk
                        .filter(Files::isRegularFile)
                        .filter(p -> p.getFileName() != null && p.getFileName().toString().toLowerCase().contains(termoLower))
                        .limit((MAX_RESULTS + 1) - resultadosUnicos.size())
                        .map(p -> p.toAbsolutePath().toString())
                        .collect(Collectors.toList());
                    
                    resultadosUnicos.addAll(parciais);
                }
            }

            List<String> resultados = new ArrayList<>(resultadosUnicos);
            StringBuilder output = new StringBuilder();

            if (resultados.isEmpty()) {
                output.append("Nenhum arquivo correspondente encontrado para o termo: '").append(termoBusca);
            } else {
                boolean hasMore = resultados.size() > MAX_RESULTS;
                int displayCount;

                output.append("Encontrados ").append(hasMore ? "mais de " + MAX_RESULTS : resultados.size())
                        .append(" arquivos.\n");

                if (hasMore) {
                    displayCount = MAX_RESULTS;
                    output.append("Exibindo os primeiros ").append(MAX_RESULTS).append(
                            " resultados. Caso o arquivo correto não esteja na lista, refine o 'termo_busca' ou especifique um 'subdiretorio'.\n\n");
                } else {
                    displayCount = resultados.size();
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