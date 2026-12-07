import React, { forwardRef, useEffect, useState } from "react";
import moment from "moment";
import { FormFeedback, Input, Label } from "reactstrap";
import ChevronLeft from "@material-ui/icons/ChevronLeft";
import ChevronRight from "@material-ui/icons/ChevronRight";
import FirstPage from "@material-ui/icons/FirstPage";
import LastPage from "@material-ui/icons/LastPage";
import ArrowUpward from "@material-ui/icons/ArrowUpward";
import "./cbs.css";

// Helpers copied from the DQR module's Cbs/common.js and Cbs/PatientList.js (only what the AHD client screens use).

// LAMISPlus colours
export const PRIMARY = "#014d88";
export const ACCENT = "rgb(153,46,98)";

export const tableIcons = {
  FirstPage: forwardRef((props, ref) => <FirstPage {...props} ref={ref} />),
  LastPage: forwardRef((props, ref) => <LastPage {...props} ref={ref} />),
  NextPage: forwardRef((props, ref) => <ChevronRight {...props} ref={ref} />),
  PreviousPage: forwardRef((props, ref) => <ChevronLeft {...props} ref={ref} />),
  SortArrow: forwardRef((props, ref) => <ArrowUpward {...props} ref={ref} />),
};

const SEVERITY = { High: "#c62828", Medium: "#ed6c02", Low: "#0277bd" };
export const SeverityBadge = ({ severity }) => (
  <span className="cbs-badge" style={{ backgroundColor: SEVERITY[severity] || "#6c757d" }}>
    {severity}
  </span>
);

export const EVENT_LABEL = {
  HIV_DIAGNOSIS: "HIV Diagnosis",
  LINKAGE_TO_CARE: "Linkage to Care",
  ART_INITIATION: "ART Initiation",
  TRANSFER_IN: "Transfer In",
  TRANSFER_OUT: "Transfer Out",
  TREATMENT_INTERRUPTION: "Treatment Interruption",
  RETURN_TO_CARE: "Return to Care",
  DEATH: "Death",
  VIRAL_LOAD: "Viral Load Test",
  EAC_SESSION: "EAC Session",
  BASELINE_CD4: "Baseline CD4 / AHD",
  POST_EAC_VIRAL_LOAD: "Post-EAC Viral Load",
  REGIMEN_SWITCH: "Regimen Line Switch",
};

export const formatDate = (value) => (value ? moment(value).format("DD MMM YYYY") : "-");
export const formatDateTime = (value) => (value ? moment(value).format("DD MMM YYYY, HH:mm") : "-");

export const tableOptions = {
  headerStyle: { backgroundColor: PRIMARY, color: "#fff" },
  search: false,
  pageSizeOptions: [10, 20, 50],
  pageSize: 10,
  debounceInterval: 400,
  draggable: false,
};

export const BackLink = ({ onClick, label }) => (
  <button type="button" className="cbs-back" onClick={onClick}>
    {"<<"} {label}
  </button>
);

export const dateRangeError = (fromLabel, toLabel) => `"${toLabel}" can't be earlier than "${fromLabel}".`;

// Dates come from <input type="date"> as YYYY-MM-DD, so comparing the strings compares the dates
export const isReversedRange = (from, to) => Boolean(from && to && to < from);

// Local date as YYYY-MM-DD (toISOString() uses UTC and can return the wrong day near midnight)
export const todayISO = () => moment().format("YYYY-MM-DD");

export const futureDateError = (label) => `"${label}" can't be a future date.`;

export const isFutureDate = (value) => Boolean(value && value > todayISO());
/**
 * Date range boxes. A reversed range is marked in red and not passed on, so the list keeps
 * showing the last valid range. Renders two grid cells, so it drops straight into a .cbs-filters row.
 */
// export const DateRangeFilter = ({
//   idPrefix, from, to, onChange, fromLabel = "Event date from", toLabel = "Event date to",
// }) => {
//   const [draft, setDraft] = useState({ from: from || "", to: to || "" });
//
//   useEffect(() => {
//     setDraft({ from: from || "", to: to || "" });
//   }, [from, to]);
//
//   const reversed = isReversedRange(draft.from, draft.to);
//
//   const update = (key) => (e) => {
//     const next = { ...draft, [key]: e.target.value };
//     setDraft(next);
//     if (!isReversedRange(next.from, next.to)) onChange(next.from, next.to);
//   };
//
//   return (
//     <>
//       <div>
//         <Label for={`${idPrefix}-from`}>{fromLabel}</Label>
//         <Input id={`${idPrefix}-from`} type="date" value={draft.from} max={draft.to || undefined}
//                invalid={reversed} onChange={update("from")} />
//       </div>
//       <div>
//         <Label for={`${idPrefix}-to`}>{toLabel}</Label>
//         <Input id={`${idPrefix}-to`} type="date" value={draft.to} min={draft.from || undefined}
//                invalid={reversed} onChange={update("to")} />
//         <FormFeedback>{dateRangeError(fromLabel, toLabel)}</FormFeedback>
//       </div>
//     </>
//   );
// };


export const DateRangeFilter = ({
                                  idPrefix, from, to, onChange, fromLabel = "Event date from", toLabel = "Event date to",
                                  disableFuture = false,
                                }) => {
  const [draft, setDraft] = useState({ from: from || "", to: to || "" });

  useEffect(() => {
    setDraft({ from: from || "", to: to || "" });
  }, [from, to]);

  const today = disableFuture ? todayISO() : undefined;
  const reversed = isReversedRange(draft.from, draft.to);
  const toInFuture = disableFuture && isFutureDate(draft.to);
  const fromInFuture = disableFuture && isFutureDate(draft.from);

  const update = (key) => (e) => {
    const next = { ...draft, [key]: e.target.value };
    setDraft(next);
    const hasFuture = disableFuture && (isFutureDate(next.from) || isFutureDate(next.to));
    if (!isReversedRange(next.from, next.to) && !hasFuture) onChange(next.from, next.to);
  };

  return (
      <>
        <div>
          <Label for={`${idPrefix}-from`}>{fromLabel}</Label>
          <Input id={`${idPrefix}-from`} type="date" value={draft.from}
                 max={draft.to || today}
                 invalid={reversed || fromInFuture} onChange={update("from")} />
          {fromInFuture && <FormFeedback>{futureDateError(fromLabel)}</FormFeedback>}
        </div>
        <div>
          <Label for={`${idPrefix}-to`}>{toLabel}</Label>
          <Input id={`${idPrefix}-to`} type="date" value={draft.to}
                 min={draft.from || undefined} max={today}
                 invalid={reversed || toInFuture} onChange={update("to")} />
          {reversed && <FormFeedback>{dateRangeError(fromLabel, toLabel)}</FormFeedback>}
          {!reversed && toInFuture && <FormFeedback>{futureDateError(toLabel)}</FormFeedback>}
        </div>
      </>
  );
};