package com.processVisualisation.virtualKitchen.auth.service;

import com.processVisualisation.virtualKitchen.auth.dto.UserRequestDTO;
import com.processVisualisation.virtualKitchen.auth.dto.UserResponseDTO;
import com.processVisualisation.virtualKitchen.auth.dto.UserUpdateDTO;
import com.processVisualisation.virtualKitchen.auth.exception.AuthException;
import com.processVisualisation.virtualKitchen.auth.exception.UserNotFoundException;
import com.processVisualisation.virtualKitchen.auth.mapper.UserMapper;
import com.processVisualisation.virtualKitchen.auth.model.User;
import com.processVisualisation.virtualKitchen.auth.repository.UserRepository;
import com.processVisualisation.virtualKitchen.common.persistence.SequenceGeneratorService;

import org.slf4j.Logger;
import com.processVisualisation.virtualKitchen.auth.event.UserDeletedEvent;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Handles general CRUD operations on
 * user accounts, delegating id generation to SequenceGeneratorService,
 * entity/DTO conversion to UserMapper, persistence to UserRepository, and
 * password hashing to PasswordEncoder.
 */
@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final UserRepository userRepository;
    private final UserUpdates userUpdates;
    private final SequenceGeneratorService sequenceGeneratorService;
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private ApplicationEventPublisher eventPublisher;

    public UserService(
            UserRepository userRepository,
            UserUpdates userUpdates,
            SequenceGeneratorService sequenceGeneratorService,
            UserMapper userMapper,
            PasswordEncoder passwordEncoder
    ) {
        this.userRepository = userRepository;
        this.userUpdates = userUpdates;
        this.sequenceGeneratorService = sequenceGeneratorService;
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
    }

    /** Optional so unit tests can build the service directly; Spring always injects it. */
    @Autowired(required = false)
    void setEventPublisher(ApplicationEventPublisher eventPublisher) {
        this.eventPublisher = eventPublisher;
    }

    /**
     * Creates a new user account, hashing the supplied password before
     * persisting it.
     *
     * @param request the payload describing the account to create
     * @return the created user
     * @throws AuthException (409) if a user with the given email already exists
     */
    public UserResponseDTO createUser(UserRequestDTO request) {

        if (userRepository.existsByEmail(request.getEmail())) {
            log.warn("event=user_create_rejected reason=account_exists");
            throw new AuthException("An account with this email already exists", HttpStatus.CONFLICT);
        }

        User user = userMapper.toEntity(request);
        user.setId(sequenceGeneratorService.generateSequence(User.SEQUENCE_NAME));
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));

        User saved = userRepository.save(user);
        log.info("event=user_created userId={}", user.getId());
        return userMapper.toDTO(saved);
    }

    /**
     * Fetches a user account by its numeric identifier.
     *
     * @param id the identifier of the user to fetch
     * @return the matching user
     * @throws UserNotFoundException if no user exists with the given id
     */
    public UserResponseDTO getUserById(Long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new UserNotFoundException("User not found with id: " + id));

        return userMapper.toDTO(user);
    }

    /**
     * Fetches a user account by its email address.
     *
     * @param email the email address of the user to fetch
     * @return the matching user
     * @throws UserNotFoundException if no user exists with the given email
     */
    public UserResponseDTO getUserByEmail(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new UserNotFoundException("User not found with email: " + email));

        return userMapper.toDTO(user);
    }

    /**
     * Updates the profile fields of an existing user account.
     *
     * @param id the identifier of the user to update
     * @param request the fields to update
     * @return the updated user
     * @throws UserNotFoundException if no user exists with the given id
     */
    public UserResponseDTO updateUser(Long id, UserUpdateDTO request) {
        if (!userRepository.existsById(id)) {
            throw new UserNotFoundException("User not found with id: " + id);
        }

        User updated = userUpdates.rename(id, request.getName());
        log.info("event=user_updated userId={}", id);
        return userMapper.toDTO(updated);
    }

    /**
     * Deletes a user account by its numeric identifier.
     *
     * @param id the identifier of the user to delete
     * @throws UserNotFoundException if no user exists with the given id
     */
    public void deleteUser(Long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new UserNotFoundException("User not found with id: " + id));

        userRepository.delete(user);
        log.info("event=user_deleted userId={}", id);
        if (eventPublisher != null) {
            eventPublisher.publishEvent(new UserDeletedEvent(id));
        }
    }
}
