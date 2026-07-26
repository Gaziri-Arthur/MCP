package br.edu.ifpr.mcp_server.mcp.tools;

import java.io.File;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;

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

public class PdfReaderTool implements McpToolDefinition {

    @Override
    public void register(SyncSpecification<SingleSessionSyncSpecification> mcp) throws Exception {
        JsonSchema inputSchema = new JsonSchema(
                "object",
                Map.of("caminho_arquivo", Map.of("type", "string", "description", "Caminho absoluto do arquivo PDF no sistema"),
                        "pagina_inicio", Map.of("type", "integer","description", "Página inicial (1-indexed). Se omitido, inicia da primeira página."),
                        "pagina_fim", Map.of("type", "integer","description","Página final (1-indexed, inclusiva). Se omitido, vai até a última página."),
                        "incluir_imagens", Map.of("type", "boolean", "description", "Se true, extrai informações sobre imagens embutidas nas páginas selecionadas.")),
                List.of("caminho_arquivo"), // apenas o caminho é obrigatório
                false,
                null,
                null);
        Tool tool = Tool.builder()
                .name("ler_pdf")
                .title("Ler Documento PDF")
                .description("Extrai texto e metadados de imagens de um arquivo PDF.")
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
            
            // 1. Extração segura de argumentos vindo do JSON-RPC
            String caminhoArquivo = (String) args.get("caminho_arquivo");
            Number pagInicioNum = (Number) args.get("pagina_inicio");
            Number pagFimNum = (Number) args.get("pagina_fim");
            Boolean incluirImagens = (Boolean) args.get("incluir_imagens");
            
            int paginaInicio = (pagInicioNum != null) ? pagInicioNum.intValue() : -1;
            int paginaFim = (pagFimNum != null) ? pagFimNum.intValue() : -1;
            boolean processarImagens = (incluirImagens != null) ? incluirImagens : false;

            File file = new File(caminhoArquivo);
            if (!file.exists()) {
                return CallToolResult.builder()
                    .content(List.of(new TextContent(null, "Erro: Arquivo PDF não encontrado no caminho: " + caminhoArquivo)))
                    .isError(true)
                    .build();
            }

            StringBuilder output = new StringBuilder();

            // 2. Carrega o PDF usando a API da versão 3.x
            try (PDDocument document = Loader.loadPDF(file)) {
                int totalPages = document.getNumberOfPages();
                
                // Ajusta limites das páginas
                int start = (paginaInicio > 0) ? paginaInicio : 1;
                int end = (paginaFim > 0 && paginaFim <= totalPages) ? paginaFim : totalPages;

                if (start > end || start > totalPages) {
                     return CallToolResult.builder()
                        .content(List.of(new TextContent(null, "Erro: Intervalo de páginas inválido. O documento possui " + totalPages + " páginas.")))
                        .isError(true)
                        .build();
                }

                // 3. Extração de Texto
                PDFTextStripper stripper = new PDFTextStripper();
                stripper.setStartPage(start);
                stripper.setEndPage(end);
                
                String text = stripper.getText(document);
                output.append("=== TEXTO EXTRAÍDO (Páginas ").append(start).append(" a ").append(end).append(") ===\n\n");
                output.append(text).append("\n");

                // 4. Mapeamento de Metadados de Imagens
                if (processarImagens) {
                    output.append("=== METADADOS DE IMAGENS ===\n");
                    boolean foundImages = false;
                    
                    // O loop usa zero-index para iterar as páginas
                    for (int i = start - 1; i < end; i++) {
                        PDPage page = document.getPage(i);
                        PDResources resources = page.getResources();
                        int imageCount = 1;
                        
                        for (COSName name : resources.getXObjectNames()) {
                            if (resources.isImageXObject(name)) {
                                PDImageXObject image = (PDImageXObject) resources.getXObject(name);
                                output.append(String.format("- Página %d | Imagem %d | Formato: %s | Dimensões: %dx%d px\n",
                                        (i + 1), imageCount++, image.getSuffix(), image.getWidth(), image.getHeight()));
                                foundImages = true;
                            }
                        }
                    }
                    if (!foundImages) {
                        output.append("Nenhuma imagem encontrada no intervalo selecionado.\n");
                    }
                }
            }

            return CallToolResult.builder()
                .content(List.of(new TextContent(null, output.toString())))
                .isError(false)
                .build();

        } catch (Exception ex) {
            return CallToolResult.builder()
                .content(List.of(new TextContent(null, "Erro interno ao processar o PDF: " + ex.getMessage())))
                .isError(true)
                .build();
        }
    }

}