package org.lamisplus.modules.hiv.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.query.NativeQuery;
import org.hibernate.type.StringType;
import org.lamisplus.modules.base.controller.apierror.EntityNotFoundException;
import org.lamisplus.modules.base.controller.apierror.RecordExistException;
import org.lamisplus.modules.hiv.domain.dto.TPtCompletionStatusInfoDTO;
import org.lamisplus.modules.hiv.domain.dto.ObservationDto;
import org.lamisplus.modules.hiv.domain.dto.ViralLoadEligibilityProjection;
import org.lamisplus.modules.hiv.domain.entity.ArtPharmacy;
import org.lamisplus.modules.hiv.domain.entity.Observation;
import org.lamisplus.modules.hiv.repositories.ArtPharmacyRepository;
import org.lamisplus.modules.hiv.repositories.ObservationRepository;
import org.lamisplus.modules.hiv.utility.Constants;
import org.lamisplus.modules.patient.domain.entity.Person;
import org.lamisplus.modules.patient.domain.entity.Visit;
import org.lamisplus.modules.patient.repository.PersonRepository;
import org.springframework.beans.BeanUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import javax.persistence.EntityManager;
import javax.persistence.PersistenceContext;
import javax.persistence.Query;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ObservationService {
    private static final double HIV_EARLY_DETECT_THRESHOLD = 1000;
    private final ObservationRepository observationRepository;
    private final PersonRepository personRepository;

    private final CurrentUserOrganizationService currentUserOrganizationService;

    private final HandleHIVVisitEncounter handleHIVisitEncounter;

    private final ArtPharmacyRepository pharmacyRepository;
    @PersistenceContext
    private EntityManager entityManager;


    public ObservationDto createAnObservation(ObservationDto observationDto) throws RecordExistException {
        try {
//            log.info("Saving an observation of type {}", observationDto.getType());

            Long personId = observationDto.getPersonId();
            Person person = getPerson(personId);
            Long orgId = currentUserOrganizationService.getCurrentUserOrganization();

            checkForExistingClinicalEvaluation(person, orgId, observationDto);

            checkForSameEncounterObservation(person, observationDto);

            processAndUpdateIptFromPharmacy(observationDto, person);

            observationDto.setFacilityId(orgId);
            Visit visit = handleHIVisitEncounter.processAndCreateVisit(personId, observationDto.getDateOfObservation());

            if (visit != null) {
                observationDto.setVisitId(visit.getId());
                observationDto.setLatitude(observationDto.getLatitude());
                observationDto.setLongitude(observationDto.getLongitude());
                String rawSource = observationDto.getSource();
                String sourceSupport;
                if (rawSource == null || rawSource.isEmpty()) {
                    sourceSupport = Constants.WEB_SOURCE;
                } else if (Constants.POC_SOURCE.equalsIgnoreCase(rawSource)) {
                    sourceSupport = Constants.POC_SOURCE;
                } else if (rawSource.toLowerCase().contains("mobile")) {
                    sourceSupport = Constants.MOBILE_SOURCE;
                } else {
                    sourceSupport = Constants.WEB_SOURCE;
                }
                observationDto.setSource(sourceSupport);
            }

//            log.info("Appending additional info and saving observation of type {}", observationDto.getType());
            appendAdditionalInfoAndSaveObservation(observationDto, person, visit);

//            log.info("Observation saved successfully ");
            return observationDto;

        } catch (RecordExistException e) {
            // Handle RecordExistException
            log.error("Record already exists: " + e.getMessage());
            throw e; // Rethrow the exception if needed

        } catch (Exception e) {
            // Handle other exceptions
            log.error("An error occurred while saving an observation");
            log.error("Error message: " + e.getMessage());
            throw new IllegalStateException("An error occurred while saving " + e.getMessage());
        }
    }

    private void checkForExistingClinicalEvaluation(Person person, Long orgId, ObservationDto observationDto)
            throws RecordExistException {
        boolean anExistingClinicalEvaluation = getAnExistingClinicalEvaluationType("Clinical evaluation", person, orgId).isEmpty();
        if (!anExistingClinicalEvaluation && observationDto.getType().equals("Clinical evaluation")) {
            throw new RecordExistException(Observation.class, "type", observationDto.getType());
        }
    }

    private void checkForSameEncounterObservation(Person person, ObservationDto observationDto)
            throws RecordExistException {
        List<Observation> personObservations = observationRepository.getAllByPersonAndFacilityIdAndArchived(person, person.getFacilityId(), 1);
        boolean sameEncounterObservation = personObservations.stream()
                .anyMatch(o -> o.getType().equals(observationDto.getType())
                        && o.getDateOfObservation().equals(observationDto.getDateOfObservation())
                        && o.getArchived() == 0);
        if (sameEncounterObservation) {
            throw new RecordExistException(Observation.class, "date of observation", "" + observationDto.getDateOfObservation());
        }
    }


    private void appendAdditionalInfoAndSaveObservation(ObservationDto observationDto, Person person, Visit visit) {
        Observation observation = new Observation();
        BeanUtils.copyProperties(observationDto, observation);
        observation.setPerson(person);
        observation.setUuid(UUID.randomUUID().toString());
        observation.setVisit(visit);
        observation.setArchived(0);

        // PART 2 (Returning Client - Transfer IN): Generate NEW enrollment session UUID
        if ("ART Transfer In".equalsIgnoreCase(observationDto.getType())) {
            String enrollmentSessionUuid = UUID.randomUUID().toString();
            observation.setEnrollmentSessionUuid(enrollmentSessionUuid);
            log.info("Part 2 (Returning Client - Transfer IN): Created NEW enrollment session UUID: {} for person ID: {}",
                     enrollmentSessionUuid, person.getId());
        }

        Observation saveObservation = observationRepository.save(observation);
        observationDto.setId(saveObservation.getId());
        observationDto.setEnrollmentSessionUuid(saveObservation.getEnrollmentSessionUuid());
    }


private void processAndUpdateIptFromPharmacy(ObservationDto observationDto, Person person) {
    ObjectMapper objectMapper = new ObjectMapper();
    if (observationDto.getType().equals("Chronic Care")) {
        JsonNode tptMonitoring = observationDto.getData().get("tptMonitoring");

        if (tptMonitoring != null && !tptMonitoring.isNull()) {
            JsonNode iptCompletionDate = tptMonitoring.get("date");
            JsonNode outComeOfIpt = tptMonitoring.get("outComeOfIpt");

            // Only proceed if either field is present and not empty
            if ((outComeOfIpt != null && !outComeOfIpt.isNull() && !outComeOfIpt.asText().isEmpty()) ||
                (iptCompletionDate != null && !iptCompletionDate.isNull() && !iptCompletionDate.asText().isEmpty())) {

                StringBuilder dateIptCompleted = new StringBuilder();
                StringBuilder iptCompletionStatus = new StringBuilder();

                if (iptCompletionDate != null && !iptCompletionDate.isNull()) {
                    dateIptCompleted.append(iptCompletionDate.asText());
                }

                if (outComeOfIpt != null && !outComeOfIpt.isNull()) {
                    iptCompletionStatus.append(outComeOfIpt.asText());
                }

                Optional<ArtPharmacy> recentIPtPharmacy = pharmacyRepository.getPharmacyIpt(person.getUuid());

                if (recentIPtPharmacy.isPresent()) {
                    ArtPharmacy artPharmacy = recentIPtPharmacy.get();
                    JsonNode ipt = artPharmacy.getIpt();

                    // Safely convert to ObjectNode
                    ObjectNode iptObject = (ipt == null || ipt.isNull())
                            ? objectMapper.createObjectNode()
                            : objectMapper.convertValue(ipt, ObjectNode.class);

                    iptObject.set("dateCompleted", (JsonNode) null);
                    iptObject.set("completionStatus", (JsonNode) null);

                    artPharmacy.setIpt(iptObject);
                    pharmacyRepository.save(artPharmacy);
                }
            }
        }
    }
}

    private List<Observation> getAnExistingClinicalEvaluationType(String type, Person person, Long orgId) {
        return observationRepository
                .getAllByTypeAndPersonAndFacilityIdAndArchived(type, person, orgId, 0);
    }


    public ObservationDto updateObservation(Long id, ObservationDto observationDto) {
        Observation existingObservation = observationRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException(Observation.class, "id", String.valueOf(id)));
        existingObservation.setType(observationDto.getType());
        existingObservation.setDateOfObservation(observationDto.getDateOfObservation());
        existingObservation.setData(observationDto.getData());
        existingObservation.setComment(observationDto.getComment());
        // NOTE: enrollmentSessionUuid is NEVER updated - it's immutable once set
        // This ensures the observation remains linked to the same enrollment cycle
        processAndUpdateIptFromPharmacy(observationDto, existingObservation.getPerson());
        Observation saveObservation = observationRepository.save(existingObservation);
        observationDto.setId(saveObservation.getId());
        observationDto.setFacilityId(saveObservation.getFacilityId());
        observationDto.setEnrollmentSessionUuid(saveObservation.getEnrollmentSessionUuid());
        return observationDto;
    }

    public ObservationDto getObservationById(Long id) {
        return convertObservationToDto(getObservation(id));
    }

    public String deleteById(Long id) {
        Observation observation = getObservation(id);
        observation.setArchived(1);
        observationRepository.save(observation);
        return "successfully";
    }

    private Observation getObservation(Long id) {
        return observationRepository.findById(id).orElseThrow(() -> new EntityNotFoundException(Observation.class, "id", Long.toString(id)));
    }

    public List<ObservationDto> getAllObservationByPerson(Long personId) {
        Person person = getPerson(personId);
        Long currentUserOrganization = currentUserOrganizationService.getCurrentUserOrganization();
        List<Observation> observations = observationRepository.getAllByPersonAndFacilityId(person, currentUserOrganization);
        return observations.stream()
                .filter(observation -> observation.getArchived() == 0)
                .map(this::convertObservationToDto).collect(Collectors.toList());


    }

    private ObservationDto convertObservationToDto(Observation observation) {
        return ObservationDto
                .builder()
                .dateOfObservation(observation.getDateOfObservation())
                .data(observation.getData())
                .personId(observation.getPerson().getId())
                .facilityId(observation.getFacilityId())
                .type(observation.getType())
                .visitId(observation.getVisit().getId())
                .id(observation.getId())
                .comment(observation.getComment())
                .enrollmentSessionUuid(observation.getEnrollmentSessionUuid())
                .build();
    }

    private Person getPerson(Long personId) {
        return personRepository.findById(personId)
                .orElseThrow(() -> new EntityNotFoundException(Person.class, "id", String.valueOf(personId)));

    }

    public Map<String, Boolean> isEligibleForIpt(Long personId) {
        Person person = getPerson(personId);
        Optional<String> iptEligiblePatientUuid =
                observationRepository.getIPTEligiblePatientUuid(person.getFacilityId(), person.getUuid());
        HashMap<String, Boolean> map = new HashMap<>();
        map.put("IPTEligibility", iptEligiblePatientUuid.isPresent());
        return map;
    }


    public Map<String, Boolean> getIsHypertensive(Long personId) {
        Person person = getPerson(personId);
        Optional<String> isHypertensivePatientUuid = observationRepository.getIsHypertensive(person.getFacilityId(), person.getUuid());
        HashMap<String, Boolean> map = new HashMap<>();
        map.put("isHypertensive", isHypertensivePatientUuid.isPresent());
        return map;
    }


    public List<TPtCompletionStatusInfoDTO> getTptCompletionStatusInformation(String personUuid) throws JsonProcessingException {
        String sqlQuery = "SELECT row_to_json(t) AS object " +
                "FROM ( " +
                "    SELECT hap.visit_date as visitdate, ho.data as observationdata, hap.extra as pharmacydata " +
                "    FROM hiv_observation ho " +
                "    INNER JOIN hiv_art_pharmacy hap ON ho.person_uuid = hap.person_uuid " +
                "    AND ho.date_of_observation = hap.visit_date " +
                "    WHERE ho.person_uuid = :personUuid " +
                "    AND ho.type = 'Chronic Care' " +
                "    AND ho.archived = 0 " +
                ") AS t";
        Query query = entityManager.createNativeQuery(sqlQuery);
        query.unwrap(NativeQuery.class).addScalar("object", StringType.INSTANCE);
        query.setParameter("personUuid", personUuid);

        List<String> observations = query.getResultList();
        List<TPtCompletionStatusInfoDTO> resultList = new ArrayList<>();

        if (observations.isEmpty()) {
            return null;
        }
        for (String jsonString : observations) {
            JsonNode json = new ObjectMapper().readTree(jsonString);

            TPtCompletionStatusInfoDTO response = new TPtCompletionStatusInfoDTO();
            response.setVisitDate(json.get("visitdate").asText());
            response.setObservationData(json.get("observationdata"));
            response.setPharmacyData(json.get("pharmacydata"));

            resultList.add(response);
        }
        return resultList;

    }

    /**
     * Get all eligible patients by facility - Returns complete response
     */
    public Map<String, Object> getAllEligiblePatientsByFacility(Long facilityId) {
        try {
            List<ViralLoadEligibilityProjection> patients =
                observationRepository.findAllEligiblePatientsByFacility(facilityId);
            Map<String, Object> response = new HashMap<String, Object>();
            response.put("success", true);
            response.put("message", "Eligible patients retrieved successfully for facility " + facilityId);
            response.put("data", patients);
            response.put("facilityId", facilityId);
            response.put("totalRecords", patients.size());

            return response;

        } catch (Exception e) {
            return buildErrorResponse("Error retrieving eligible patients for facility " + facilityId + ": " + e.getMessage());
        }
    }

    private Map<String, Object> buildErrorResponse(String message) {
        Map<String, Object> errorResponse = new HashMap<String, Object>();
        errorResponse.put("success", false);
        errorResponse.put("message", message);
        errorResponse.put("data", null);
        return errorResponse;
    }

    public Map<String, Object> updateFinalHivTestResultFromEarlyDetect(String patientUuid, String result, Long htsEncounterId, String dateOfFinalHivTestDone ) {
        try {
            double numericResult;
            try {
                numericResult = Double.parseDouble(result);
            } catch (NumberFormatException | NullPointerException e) {
                return buildErrorResponse("Invalid result value '" + result + "' for htsEncounterId " + htsEncounterId
                        + ": must be a numeric string");
            }

            String finalHivTestResult = (numericResult < HIV_EARLY_DETECT_THRESHOLD)
                    ? "Negative"
                    : "Positive";

            int updated = observationRepository.updateFinalHivTestResult(htsEncounterId, patientUuid, finalHivTestResult, dateOfFinalHivTestDone);

            if (updated == 0) {
                return buildErrorResponse("No observation found for htsEncounterId " + htsEncounterId
                        + " and patientUuid " + patientUuid);
            }

            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("message", "HIV test result updated successfully");
            response.put("htsEncounterId", htsEncounterId);
            response.put("patientUuid", patientUuid);
            response.put("dateOfFinalHivTestDone", dateOfFinalHivTestDone); // <--- Added to response
            response.put("finalHivTestResult", finalHivTestResult);
            return response;

        } catch (Exception e) {
            return buildErrorResponse("Error updating HIV test result for htsEncounterId "
                    + htsEncounterId + ": " + e.getMessage());
        }
    }

    public Boolean isDqrModuleInstalled() {
        Boolean installed = observationRepository.isDqrModuleInstalled();
        return installed != null ? installed : false;
    }
}
