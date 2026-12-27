using System.Text;
using System.Text.Json;
using MediaBrowser.Common.Configuration;
using Microsoft.Extensions.Logging;

namespace Jellyfin.Plugin.SelectionTvPrivate;

public sealed class MesEcransService
{
    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNameCaseInsensitive = true,
        WriteIndented = true
    };

    private readonly string _configPath;
    private readonly string _defaultReviewsPath;
    private readonly ILogger<MesEcransService> _logger;
    private readonly SemaphoreSlim _lock = new(1, 1);

    private string? _cachedJson;
    private string _cachedStamp = "";

    public MesEcransService(IApplicationPaths applicationPaths, ILogger<MesEcransService> logger)
    {
        _logger = logger;
        var dir = Path.Combine(applicationPaths.PluginConfigurationsPath, "Jellyfin.Plugin.SelectionTvPrivate");
        _configPath = Path.Combine(dir, "config.json");
        _defaultReviewsPath = Path.Combine(dir, "mes-ecrans-avis-tv.json");
    }

    public async Task<string?> GetPayloadJsonAsync(CancellationToken cancellationToken)
    {
        await _lock.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            var cfg = LoadConfig();
            var path = cfg?.MesEcransTvPath?.Trim();
            if (string.IsNullOrWhiteSpace(path) || !File.Exists(path))
            {
                return null;
            }

            var stamp = $"{path}:{File.GetLastWriteTimeUtc(path).Ticks}:{new FileInfo(path).Length}";
            if (_cachedJson is not null && _cachedStamp == stamp)
            {
                return _cachedJson;
            }

            _cachedJson = await File.ReadAllTextAsync(path, Encoding.UTF8, cancellationToken).ConfigureAwait(false);
            _cachedStamp = stamp;
            return _cachedJson;
        }
        catch (Exception ex)
        {
            _logger.LogWarning(ex, "Unable to read Mes écrans TV payload");
            return null;
        }
        finally
        {
            _lock.Release();
        }
    }

    public async Task<MesEcransReviewsEnvelope> GetReviewsAsync(CancellationToken cancellationToken)
    {
        await _lock.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            var path = ResolveReviewsPath(LoadConfig());
            return await ReadReviewsUnlockedAsync(path, cancellationToken).ConfigureAwait(false);
        }
        finally
        {
            _lock.Release();
        }
    }

    public async Task<MesEcransReviewsEnvelope> AddReviewAsync(MesEcransReviewRequest request, CancellationToken cancellationToken)
    {
        await _lock.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            var path = ResolveReviewsPath(LoadConfig());
            var existing = await ReadReviewsUnlockedAsync(path, cancellationToken).ConfigureAwait(false);
            var list = existing.Items.ToList();

            var title = (request.Title ?? "").Trim();
            var entry = new MesEcransReviewItem
            {
                Date = DateTime.Now.ToString("yyyy-MM-dd"),
                Title = title,
                Year = request.Year,
                JellyfinId = string.IsNullOrWhiteSpace(request.JellyfinId) ? null : request.JellyfinId.Trim(),
                Verdict = (request.Verdict ?? "").Trim(),
                Rating = request.Rating is >= 1 and <= 10 ? request.Rating : null,
                Comment = string.IsNullOrWhiteSpace(request.Comment) ? null : request.Comment.Trim()
            };

            list.RemoveAll(x =>
                (!string.IsNullOrWhiteSpace(entry.JellyfinId) && string.Equals(x.JellyfinId, entry.JellyfinId, StringComparison.OrdinalIgnoreCase)) ||
                (string.Equals(x.Title, entry.Title, StringComparison.OrdinalIgnoreCase) && x.Year == entry.Year));
            list.Insert(0, entry);

            var envelope = new MesEcransReviewsEnvelope
            {
                UpdatedAt = DateTimeOffset.UtcNow,
                Items = list
            };

            var dir = Path.GetDirectoryName(path);
            if (!string.IsNullOrWhiteSpace(dir))
            {
                Directory.CreateDirectory(dir);
            }

            var tmp = path + ".tmp";
            var json = JsonSerializer.Serialize(envelope, JsonOptions);
            await File.WriteAllTextAsync(tmp, json, new UTF8Encoding(false), cancellationToken).ConfigureAwait(false);
            File.Move(tmp, path, overwrite: true);
            return envelope;
        }
        finally
        {
            _lock.Release();
        }
    }

    private string ResolveReviewsPath(PrivateUploadsConfig? cfg)
    {
        var custom = cfg?.MesEcransReviewsPath?.Trim();
        return string.IsNullOrWhiteSpace(custom) ? _defaultReviewsPath : custom;
    }

    private static async Task<MesEcransReviewsEnvelope> ReadReviewsUnlockedAsync(string path, CancellationToken cancellationToken)
    {
        if (!File.Exists(path))
        {
            return new MesEcransReviewsEnvelope { UpdatedAt = DateTimeOffset.UtcNow, Items = Array.Empty<MesEcransReviewItem>() };
        }

        try
        {
            var raw = await File.ReadAllTextAsync(path, Encoding.UTF8, cancellationToken).ConfigureAwait(false);
            var parsed = JsonSerializer.Deserialize<MesEcransReviewsEnvelope>(raw, JsonOptions);
            return parsed ?? new MesEcransReviewsEnvelope { UpdatedAt = DateTimeOffset.UtcNow, Items = Array.Empty<MesEcransReviewItem>() };
        }
        catch
        {
            return new MesEcransReviewsEnvelope { UpdatedAt = DateTimeOffset.UtcNow, Items = Array.Empty<MesEcransReviewItem>() };
        }
    }

    private PrivateUploadsConfig? LoadConfig()
    {
        if (!File.Exists(_configPath))
        {
            return null;
        }

        try
        {
            return JsonSerializer.Deserialize<PrivateUploadsConfig>(File.ReadAllText(_configPath), JsonOptions);
        }
        catch
        {
            return null;
        }
    }
}
