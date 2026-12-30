package com.referidos.app.segurosref.validators;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;

import com.referidos.app.segurosref.helpers.BindingHelper;
import com.referidos.app.segurosref.helpers.DataHelper;
import com.referidos.app.segurosref.helpers.ValidateInputHelper;
import com.referidos.app.segurosref.requests.ChangePwdRequest;
import com.referidos.app.segurosref.requests.UserRegisterRequest;
import com.referidos.app.segurosref.requests.UserUpdateRequest;

@Component
@RequiredArgsConstructor
public class UserValidator implements Validator {

    private final ValidateInputHelper validateInput;

    @SuppressWarnings("null")
    @Override
    public boolean supports(Class<?> clazz) {
        return clazz.isAssignableFrom(UserRegisterRequest.class) ||
                clazz.isAssignableFrom(UserUpdateRequest.class) ||
                clazz.isAssignableFrom(ChangePwdRequest.class);
    }

    @SuppressWarnings("null")
    @Override
    public void validate(Object target, Errors errors) {
        UserRegisterRequest user = (UserRegisterRequest) target;

        String name = this.validateInput.verifyName(user.name());
        String surname = this.validateInput.verifySurname(user.surname());
        String email = this.validateInput.verifyEmail(user.email());
        String pwd = this.validateInput.verifyPwd(user.pwd());

        this.verifyData(name, surname, email, pwd, errors);
    }

    public void validateUpdate(Object target, BindingHelper bindingHelper) {
        UserUpdateRequest user = (UserUpdateRequest) target;

        String name = this.validateInput.verifyName(user.name());
        String surname = this.validateInput.verifySurname(user.surname());
        String phone = "";
        String address = "";
        String dateOfBirth = "";
        try {
            if (!com.referidos.app.segurosref.services.ProfileRequirements.validBirthDate(java.time.LocalDate.parse(user.dateOfBirth()),com.referidos.app.segurosref.services.ProfileRequirements.today())) dateOfBirth="Debes tener entre 19 y 89 anos cumplidos";
        } catch (RuntimeException e) {dateOfBirth="Ingresa una fecha de nacimiento valida";}
        if(!com.referidos.app.segurosref.services.ProfileRequirements.validPhone(user.phone()))phone="Ingresa un telefono chileno valido";
        if(user.streetName()==null||user.streetName().isBlank()||user.streetName().length()>100)bindingHelper.addError("streetName","Ingresa la calle del domicilio");
        if(user.building()==null||user.building()<1)bindingHelper.addError("building","Ingresa un numero de domicilio valido");
        if(user.regionCode()==null||!user.regionCode().matches("[0-9]{2}"))bindingHelper.addError("regionCode","Selecciona una region");
        if(user.communeCode()==null||!user.communeCode().matches("[0-9]{5}"))bindingHelper.addError("communeCode","Selecciona una comuna");
        if(user.city()==null||user.city().isBlank()||user.city().length()>80)bindingHelper.addError("city","Ingresa la ciudad");
        String profilePicture = this.validateInput.verifyProfilePictureOptional(user.profilePicture());

        if (!name.equals("")) {
            bindingHelper.addError("name", name);
        }
        if (!surname.equals("")) {
            bindingHelper.addError("surname", surname);
        }
        if (!phone.equals("")) {
            bindingHelper.addError("phone", phone);
        }
        if (!address.equals("")) {
            bindingHelper.addError("address", address);
        }
        if (!dateOfBirth.equals("")) {
            bindingHelper.addError("dateOfBirth", dateOfBirth);
        }
        if (!profilePicture.equals("")) {
            bindingHelper.addError("profilePicture", profilePicture);
        }
    }

    @SuppressWarnings("null")
    public void validatePasswordChanged(Object target, Errors errors) {
        ChangePwdRequest changePwd = (ChangePwdRequest) target;

        // Variables que contienen los mensajes de error
        String oldPwd = (DataHelper.isNull(changePwd.oldPwd())) ? "is required" : "";
        String newPwd = validateInput.verifyPwd(changePwd.newPwd());

        if (!oldPwd.equals("")) {
            errors.rejectValue("oldPwd", null, oldPwd);
        }
        if (!newPwd.equals("")) {
            errors.rejectValue("newPwd", null, newPwd);
        }
        if (newPwd.equals("") && oldPwd.equals("")) {
            // Si ambos campos no tienen mensaje de error, o sea son vacíos, es porque
            // tienen almacenado un valor correcto,
            // pero, ahora, abordamos el caso de que sean iguales, porque no tiene caso
            // cambiar la contraseña, si va a ser
            // la misma.
            if (changePwd.newPwd().equals(changePwd.oldPwd())) {
                errors.rejectValue("newPwd", null, "needs to be different from the oldPwd");
            }
        }

    }

    @SuppressWarnings("null")
    private void verifyData(String name, String surname, String email, String pwd, Errors errors) {
        if (!name.equals("")) {
            errors.rejectValue("name", null, name);
        }
        if (!surname.equals("")) {
            errors.rejectValue("surname", null, surname);
        }
        if (!email.equals("")) {
            errors.rejectValue("email", null, email);
        }
        if (!pwd.equals("")) {
            errors.rejectValue("pwd", null, pwd);
        }
    }

}
