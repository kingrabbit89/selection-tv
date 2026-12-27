using System.Text.Json;
using MediaBrowser.Common.Configuration;
using Microsoft.Extensions.Logging;

namespace Jellyfin.Plugin.SelectionTvPrivate;

public sealed class PersonalSignalsService
{
    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNameCaseInsensitive = true
    };

    private readonly string _configPath;
    private readonly ILogger<PersonalSignalsService> _logger;
    private readonly SemaphoreSlim _lock = new(1, 1);
    private PersonalSignalsEnvelope? _cache;
    private string _cacheStamp = "";

    public PersonalSignalsService(IApplicationPaths applicationPaths, ILogger<PersonalSignalsService> logger)
    {
        _logger = logger;
        var dir = Path.Combine(applicationPaths.PluginConfigurationsPath, "Jellyfin.Plugin.SelectionTvPrivate");
        _configPath = Path.Combine(dir, "config.json");
    }

    public async Task<PersonalSignalsEnvelope> GetSignalsAsync(CancellationToken cancellationToken)
    {
        await _lock.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            var cfg = LoadConfig();
            if (cfg is null)
            {
                return new PersonalSignalsEnvelope();
            }

            var paths = new[] { cfg.SensCritiqueMoviesPath, cfg.SensCritiqueSeriesPath }
                .Where(p => !string.IsNullOrWhiteSpace(p) && File.Exists(p))
                .Select(p => p!)
                .ToList();

            var stamp = string.Join("|", new[]
            {
                File.Exists(_configPath) ? File.GetLastWriteTimeUtc(_configPath).Ticks.ToString() : "0"
            }.Concat(paths.Select(p => $"{p}:{File.GetLastWriteTimeUtc(p).Ticks}")));

            if (_cache is not null && _cacheStamp == stamp)
            {
                return _cache;
            }

            var wishes = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            var rated = new List<PersonalRatedItem>();
            var directorStats = new Dictionary<string, (int Count, double Sum, int Hearts)>(StringComparer.OrdinalIgnoreCase);

            foreach (var path in paths)
            {
                try
                {
                    using var stream = File.OpenRead(path);
                    using var doc = await JsonDocument.ParseAsync(stream, cancellationToken: cancellationToken).ConfigureAwait(false);
                    if (doc.RootElement.ValueKind != JsonValueKind.Array)
                    {
                        continue;
                    }

                    foreach (var el in doc.RootElement.EnumerateArray())
                    {
                        var title = el.TryGetProperty("titre", out var tProp) ? tProp.GetString()?.Trim() : null;
                        var original = el.TryGetProperty("original", out var oProp) && oProp.ValueKind == JsonValueKind.String
                            ? oProp.GetString()?.Trim()
                            : null;
                        if (string.IsNullOrWhiteSpace(title))
                        {
                            continue;
                        }

                        var seen = el.TryGetProperty("vu", out var vProp) && vProp.ValueKind == JsonValueKind.True;
                        var wish = el.TryGetProperty("envie", out var eProp) && eProp.ValueKind == JsonValueKind.True;
                        var heart = el.TryGetProperty("coeur", out var cProp) && cProp.ValueKind == JsonValueKind.True;
                        double? rating = el.TryGetProperty("note", out var nProp) && nProp.ValueKind == JsonValueKind.Number
                            ? nProp.GetDouble()
                            : null;

                        if (wish && !seen)
                        {
                            wishes.Add(title);
                            if (!string.IsNullOrWhiteSpace(original))
                            {
                                wishes.Add(original);
                            }
                        }

                        if (rating.HasValue)
                        {
                            rated.Add(new PersonalRatedItem
                            {
                                Title = title,
                                Rating = rating.Value,
                                Heart = heart
                            });

                            if (el.TryGetProperty("realisateurs", out var rProp) && rProp.ValueKind == JsonValueKind.Array)
                            {
                                foreach (var d in rProp.EnumerateArray())
                                {
                                    var dir = d.GetString()?.Trim();
                                    if (string.IsNullOrWhiteSpace(dir))
                                    {
                                        continue;
                                    }

                                    directorStats.TryGetValue(dir, out var st);
                                    directorStats[dir] = (st.Count + 1, st.Sum + rating.Value, st.Hearts + (heart ? 1 : 0));
                                }
                            }
                        }
                    }
                }
                catch (Exception ex)
                {
                    _logger.LogWarning(ex, "Unable to parse SensCritique signals from {Path}", path);
                }
            }

            var favDirectors = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            if (cfg.FavoriteDirectors is not null)
            {
                foreach (var d in cfg.FavoriteDirectors.Where(x => !string.IsNullOrWhiteSpace(x)))
                {
                    favDirectors.Add(d.Trim());
                }
            }

            foreach (var kv in directorStats)
            {
                var avg = kv.Value.Count > 0 ? kv.Value.Sum / kv.Value.Count : 0;
                if ((kv.Value.Count >= 3 && avg >= 7.8) || kv.Value.Hearts >= 2)
                {
                    favDirectors.Add(kv.Key);
                }
            }

            _cache = new PersonalSignalsEnvelope
            {
                Wishes = wishes.ToList(),
                FavoriteDirectors = favDirectors.ToList(),
                Rated = rated
            };
            _cacheStamp = stamp;
            return _cache;
        }
        finally
        {
            _lock.Release();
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
