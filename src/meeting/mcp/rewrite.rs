use color_eyre::eyre::Result;
use rmcp::handler::server::wrapper::Parameters;
use rmcp::model::CallToolResult;
use rmcp::{ErrorData, schemars, tool, tool_router};
use serde::{Deserialize, Serialize};

use super::{MeetingServer, reply};
use crate::control::rewrite;

#[derive(Debug, Deserialize, schemars::JsonSchema)]
struct ListRewriteModelsArgs {
    /// Ollama base URL for this call. Defaults to the saved Ollama URL.
    base_url: Option<String>,
}

#[derive(Debug, Deserialize, schemars::JsonSchema)]
struct SetRewriteProviderArgs {
    /// Saved rewrite provider: opencode or local (Ollama).
    provider: String,
    /// Also save this Ollama base URL.
    base_url: Option<String>,
}

#[derive(Debug, Deserialize, schemars::JsonSchema)]
struct SetRewriteModelArgs {
    /// Ollama model name, or OpenCode provider/model for an OpenCode mode.
    model: String,
    /// Mode name (case-insensitive, including Global). Omit for the default Ollama model.
    mode: Option<String>,
}

#[tool_router(router = rewrite_tools, vis = "pub(super)")]
impl MeetingServer {
    #[tool(
        description = "Read the saved rewrite provider, Ollama URL and default model, lab state, and Ollama availability.",
        annotations(read_only_hint = true, open_world_hint = true)
    )]
    async fn rewrite_status(&self) -> Result<CallToolResult, ErrorData> {
        run(rewrite::status).await
    }

    #[tool(
        description = "List installed models from the configured Ollama server or a supplied base URL.",
        annotations(read_only_hint = true, open_world_hint = true)
    )]
    async fn list_rewrite_models(
        &self,
        Parameters(args): Parameters<ListRewriteModelsArgs>,
    ) -> Result<CallToolResult, ErrorData> {
        run(move || rewrite::models(args.base_url)).await
    }

    #[tool(
        description = "Save the rewrite provider (opencode or local) and optionally the Ollama base URL through the running Hex.",
        annotations(
            read_only_hint = false,
            destructive_hint = false,
            idempotent_hint = true,
            open_world_hint = false
        )
    )]
    async fn set_rewrite_provider(
        &self,
        Parameters(args): Parameters<SetRewriteProviderArgs>,
    ) -> Result<CallToolResult, ErrorData> {
        run(move || rewrite::write(rewrite::set_provider(args.provider, args.base_url))).await
    }

    #[tool(
        description = "Set the default Ollama model, or a named mode's rewrite model, through the running Hex.",
        annotations(
            read_only_hint = false,
            destructive_hint = false,
            idempotent_hint = true,
            open_world_hint = false
        )
    )]
    async fn set_rewrite_model(
        &self,
        Parameters(args): Parameters<SetRewriteModelArgs>,
    ) -> Result<CallToolResult, ErrorData> {
        run(move || {
            let command = rewrite::set_model(args.model, args.mode)
                .map_err(|error| color_eyre::eyre::eyre!(error.message))?;
            rewrite::write(command)
        })
        .await
    }
}

async fn run<T: Serialize>(
    work: impl FnOnce() -> Result<T> + Send + 'static,
) -> Result<CallToolResult, ErrorData> {
    let result = tokio::task::spawn_blocking(move || Ok(serde_json::to_string(&work()?)?))
        .await
        .map_err(|error| ErrorData::internal_error(error.to_string(), None))?;
    reply(result)
}
