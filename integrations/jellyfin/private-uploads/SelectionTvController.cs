using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;

namespace Jellyfin.Plugin.SelectionTvPrivate;

[ApiController]
[Authorize]
[Route("SelectionTv")]
public sealed class SelectionTvController : ControllerBase
{
    private readonly ForumUploadsService _service;
    private readonly PublicMetadataService _metadata;
    private readonly WatchlistService _watchlist;
    private readonly PersonalSignalsService _signals;

    public SelectionTvController(
        ForumUploadsService service,
        PublicMetadataService metadata,
        WatchlistService watchlist,
        PersonalSignalsService signals)
    {
        _service = service;
        _metadata = metadata;
        _watchlist = watchlist;
        _signals = signals;
    }

    private string CurrentUserKey()
    {
        return User.FindFirst("Jellyfin-UserId")?.Value
            ?? User.FindFirst("sub")?.Value
            ?? User.Identity?.Name
            ?? "default";
    }

    [HttpGet("Uploads")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public async Task<ActionResult<ForumUploadsEnvelope>> GetUploads(
        [FromQuery] int hours = 24,
        CancellationToken cancellationToken = default)
    {
        try
        {
            return Ok(await _service.GetUploadsAsync(hours, cancellationToken).ConfigureAwait(false));
        }
        catch (Exception ex)
        {
            return Problem(
                title: "Selection TV private uploads unavailable",
                detail: ex.Message,
                statusCode: StatusCodes.Status503ServiceUnavailable);
        }
    }
    [HttpPost("Enrich")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public async Task<ActionResult<MetadataEnrichmentResult>> Enrich(
        [FromBody] MetadataEnrichmentRequest request,
        CancellationToken cancellationToken = default)
    {
        if (string.IsNullOrWhiteSpace(request.Title) && string.IsNullOrWhiteSpace(request.ImdbId))
        {
            return BadRequest();
        }

        return Ok(await _metadata.EnrichAsync(request, cancellationToken).ConfigureAwait(false));
    }

    [HttpGet("Watchlist")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public async Task<ActionResult<WatchlistEnvelope>> GetWatchlist(CancellationToken cancellationToken = default)
    {
        return Ok(await _watchlist.GetAsync(CurrentUserKey(), cancellationToken).ConfigureAwait(false));
    }

    [HttpPost("Watchlist")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public async Task<ActionResult<WatchlistEnvelope>> UpsertWatchlist(
        [FromBody] WatchlistItem item,
        CancellationToken cancellationToken = default)
    {
        if (item is null || (string.IsNullOrWhiteSpace(item.Title) && string.IsNullOrWhiteSpace(item.Key)))
        {
            return BadRequest();
        }

        return Ok(await _watchlist.UpsertAsync(CurrentUserKey(), item, cancellationToken).ConfigureAwait(false));
    }

    [HttpDelete("Watchlist")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public async Task<ActionResult<WatchlistEnvelope>> DeleteWatchlist(
        [FromQuery] string key,
        CancellationToken cancellationToken = default)
    {
        if (string.IsNullOrWhiteSpace(key))
        {
            return BadRequest();
        }

        return Ok(await _watchlist.RemoveAsync(CurrentUserKey(), key, cancellationToken).ConfigureAwait(false));
    }

    [HttpGet("PersonalSignals")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public async Task<ActionResult<PersonalSignalsEnvelope>> GetPersonalSignals(CancellationToken cancellationToken = default)
    {
        return Ok(await _signals.GetSignalsAsync(cancellationToken).ConfigureAwait(false));
    }

}
