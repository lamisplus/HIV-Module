import React, { useCallback, useEffect, useRef, useState } from "react";
import { Button } from "semantic-ui-react";
import { toast } from "react-toastify";
import { FaSyncAlt } from "react-icons/fa";
import ahdApi, { errorMessage } from "./ahdApi";
import { ACCENT, formatDate, formatDateTime } from "./common";
import ClientList from "./ClientList";
import ClientAssessment from "./ClientAssessment";
import "./ahd.css";

/**
 * AHD Client List, ported from the DQR module's AHD Alert Monitoring tab (client list part only).
 * Data comes from DQR's /api/v1/dqr/ahd endpoints. Filters live here, so going back from a
 * client shows the same list.
 */
const Ahd = () => {
  const [overview, setOverview] = useState(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState(null);
  const [preset, setPreset] = useState({});
  const [personUuid, setPersonUuid] = useState(null);
  // bumped after a refresh finishes so the client list reloads
  const [listVersion, setListVersion] = useState(0);
  const pollRef = useRef(null);

  const loadOverview = useCallback(() => {
    return ahdApi
      .overview()
      .then((data) => {
        setOverview(data);
        setLoadError(null);
        return data;
      })
      .catch((error) => {
        setLoadError(errorMessage(error, "Could not load AHD monitoring data."));
        return null;
      })
      .finally(() => setLoading(false));
  }, []);

  const stopPolling = () => {
    if (pollRef.current) {
      clearInterval(pollRef.current);
      pollRef.current = null;
    }
  };

  const startPolling = useCallback(() => {
    stopPolling();
    pollRef.current = setInterval(() => {
      ahdApi
        .refreshStatus()
        .then((status) => {
          if (!status.processing) {
            stopPolling();
            loadOverview().then((data) => {
              if (data && data.latestRunFailed) toast.error("The AHD refresh failed. The previous results are still shown.");
              else toast.success("AHD monitoring data refreshed.");
              setListVersion((v) => v + 1);
            });
          }
        })
        .catch(() => stopPolling());
    }, 4000);
  }, [loadOverview]);

  useEffect(() => {
    loadOverview().then((data) => {
      if (data && data.processing) startPolling();
    });
    return stopPolling;
  }, [loadOverview, startPolling]);

  const refresh = () => {
    ahdApi
      .refresh()
      .then((data) => {
        setOverview((old) => ({ ...(old || {}), ...data, processing: true }));
        toast.info(data.started ? "Re-evaluating AHD rules. This can take a minute." : "A refresh is already running.");
        startPolling();
      })
      .catch((error) => toast.error(errorMessage(error)));
  };

  const openClient = (id) => {
    setPersonUuid(id);
    window.scrollTo(0, 0);
  };

  if (loading) return <div className="cbs-empty">Loading AHD monitoring data...</div>;

  const processing = overview && overview.processing;
  const lastRefresh = overview && overview.lastSuccessfulRefresh;

  return (
    <div className="cbs ahd">
      {loadError && !overview && <div className="cbs-warning error">{loadError}</div>}

      {overview && (
        <>
          <div className="cbs-context">
            <span>
              Facility: <strong>{overview.facilityName || "-"}</strong>
            </span>
            <span>
              Assessed as of: <strong>{formatDate(overview.asOfDate)}</strong>
            </span>
            <span>
              Last successful refresh: <strong>{lastRefresh ? formatDateTime(lastRefresh.finishedAt) : "Never"}</strong>
            </span>
            <Button
              className="cbs-refresh-btn"
              style={{ backgroundColor: ACCENT, color: "#fff" }}
              onClick={refresh}
              disabled={processing}
              loading={processing}
            >
              <FaSyncAlt /> {processing ? "Refreshing AHD data..." : "Refresh AHD data"}
            </Button>
          </div>

          {processing && (
            <div className="cbs-warning">AHD rules are being re-evaluated. The list updates automatically when it finishes.</div>
          )}
          {!processing && !lastRefresh && (
            <div className="cbs-warning">
              AHD monitoring has not been run for this facility yet. Click <strong>Refresh AHD data</strong> to run it now;
              it also runs automatically every night.
            </div>
          )}
          {overview.stale && !processing && lastRefresh && (
            <div className="cbs-warning">
              Stale data: the last successful refresh was on {formatDateTime(lastRefresh.finishedAt)}. Figures may be out of date.
            </div>
          )}
          {overview.latestRunFailed && !processing && (
            <div className="cbs-warning error">
              The latest refresh failed{overview.latestRun && overview.latestRun.errorMessage ? `: ${overview.latestRun.errorMessage}` : ""}.
              The results shown are from the last successful refresh.
            </div>
          )}
        </>
      )}

      {personUuid ? (
        <ClientAssessment personUuid={personUuid} onBack={() => setPersonUuid(null)} />
      ) : (
        <ClientList key={listVersion} preset={preset} onPresetChange={setPreset} onOpenClient={openClient} />
      )}
    </div>
  );
};

export default Ahd;
